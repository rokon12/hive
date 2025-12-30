#!/bin/bash

set -e

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
CYAN='\033[0;36m'
NC='\033[0m' # No Color

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"
RECORDINGS_DIR="$SCRIPT_DIR/recordings"

# Default values
TEST_DURATION="60s"
TEST_VUS="50"

usage() {
    echo -e "${BLUE}Usage:${NC} $0 [OPTIONS]"
    echo ""
    echo "Run benchmark with Java Flight Recorder profiling"
    echo ""
    echo "Options:"
    echo "  -d, --duration    Test duration (default: 60s)"
    echo "  -v, --vus         Virtual users (default: 50)"
    echo "  -c, --clean       Clean up after test"
    echo "  -a, --analyze     Only analyze existing recordings"
    echo "  -h, --help        Show this help message"
    echo ""
    echo "Examples:"
    echo "  $0                      # Run 60s benchmark with JFR"
    echo "  $0 -d 120s -v 100       # 2 minute test with 100 VUs"
    echo "  $0 -a                   # Analyze existing recordings"
    echo "  $0 -c                   # Run and cleanup containers after"
}

log_info() {
    echo -e "${BLUE}[INFO]${NC} $1"
}

log_success() {
    echo -e "${GREEN}[SUCCESS]${NC} $1"
}

log_warn() {
    echo -e "${YELLOW}[WARN]${NC} $1"
}

log_header() {
    echo ""
    echo -e "${CYAN}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"
    echo -e "${CYAN}  $1${NC}"
    echo -e "${CYAN}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"
}

check_jfr_tool() {
    if ! command -v jfr &> /dev/null; then
        log_warn "JFR CLI tool not found. Install JDK 17+ for 'jfr' command."
        log_warn "You can still open .jfr files in JDK Mission Control or IntelliJ."
        return 1
    fi
    return 0
}

wait_for_service() {
    local url=$1
    local name=$2
    local max_attempts=30
    local attempt=1

    log_info "Waiting for $name to be ready..."
    while [ $attempt -le $max_attempts ]; do
        if curl -sf "${url}/actuator/health" > /dev/null 2>&1; then
            log_success "$name is ready!"
            return 0
        fi
        echo -n "."
        sleep 2
        attempt=$((attempt + 1))
    done
    echo ""
    log_warn "$name did not become ready in time"
    return 1
}

start_jfr_services() {
    log_header "Starting JFR-enabled Services"

    cd "$PROJECT_DIR"

    # Clean old recordings
    rm -f "$RECORDINGS_DIR"/*.jfr 2>/dev/null || true

    # Start postgres and JFR-enabled services
    docker compose --profile jfr up -d postgres hive-reactive-jfr hive-vthreads-jfr

    # Wait for services (JFR services use ports 9081/9082)
    wait_for_service "http://localhost:9081" "hive-reactive-jfr"
    wait_for_service "http://localhost:9082" "hive-vthreads-jfr"

    log_success "JFR-enabled services are running!"
}

run_load_test() {
    log_header "Running Load Test (${TEST_DURATION}, ${TEST_VUS} VUs)"

    # Create a simple inline k6 script for JFR testing
    # JFR services run on ports 9081/9082
    k6 run --duration "$TEST_DURATION" --vus "$TEST_VUS" - <<'EOF'
import http from 'k6/http';
import { check, sleep } from 'k6';

const REACTIVE_URL = __ENV.REACTIVE_URL || 'http://localhost:9081';
const VTHREADS_URL = __ENV.VTHREADS_URL || 'http://localhost:9082';
const sensors = ['t-1', 't-2', 't-3', 't-4', 't-5', 't-6'];

export default function () {
    const payload = JSON.stringify({
        sensorId: sensors[Math.floor(Math.random() * sensors.length)],
        temperature: parseFloat((18 + Math.random() * 12).toFixed(1)),
        timestamp: new Date().toISOString(),
    });
    const params = { headers: { 'Content-Type': 'application/json' } };

    // Hit both endpoints
    const r1 = http.post(`${REACTIVE_URL}/api/readings`, payload, params);
    const r2 = http.post(`${VTHREADS_URL}/api/readings`, payload, params);

    check(r1, { 'reactive ok': (r) => r.status === 200 });
    check(r2, { 'vthreads ok': (r) => r.status === 200 });

    sleep(0.05);
}
EOF

    log_success "Load test completed!"
}

stop_and_collect() {
    log_header "Dumping JFR Recordings"

    cd "$PROJECT_DIR"

    # Explicitly dump JFR recordings using jcmd before stopping
    log_info "Dumping reactive JFR recording..."
    docker compose --profile jfr exec -T hive-reactive-jfr \
        jcmd 1 JFR.dump name=1 filename=/recordings/reactive.jfr 2>/dev/null || \
        docker compose --profile jfr exec -T hive-reactive-jfr \
        jcmd 7 JFR.dump name=1 filename=/recordings/reactive.jfr 2>/dev/null || \
        log_warn "Could not dump reactive recording"

    log_info "Dumping vthreads JFR recording..."
    docker compose --profile jfr exec -T hive-vthreads-jfr \
        jcmd 1 JFR.dump name=1 filename=/recordings/vthreads.jfr 2>/dev/null || \
        docker compose --profile jfr exec -T hive-vthreads-jfr \
        jcmd 7 JFR.dump name=1 filename=/recordings/vthreads.jfr 2>/dev/null || \
        log_warn "Could not dump vthreads recording"

    sleep 1

    log_header "Stopping Services"
    docker compose --profile jfr stop hive-reactive-jfr hive-vthreads-jfr

    # Check if recordings exist and have content
    echo ""
    if [ -f "$RECORDINGS_DIR/reactive.jfr" ] && [ -s "$RECORDINGS_DIR/reactive.jfr" ]; then
        log_success "Reactive JFR recording collected!"
    else
        log_warn "Reactive recording missing or empty"
    fi

    if [ -f "$RECORDINGS_DIR/vthreads.jfr" ] && [ -s "$RECORDINGS_DIR/vthreads.jfr" ]; then
        log_success "VThreads JFR recording collected!"
    else
        log_warn "VThreads recording missing or empty"
    fi

    echo ""
    ls -lh "$RECORDINGS_DIR"/*.jfr 2>/dev/null || true
}

analyze_recordings() {
    log_header "Analyzing JFR Recordings"

    if ! check_jfr_tool; then
        echo ""
        echo "To analyze manually, open these files in JDK Mission Control or IntelliJ:"
        echo "  - $RECORDINGS_DIR/reactive.jfr"
        echo "  - $RECORDINGS_DIR/vthreads.jfr"
        return
    fi

    echo ""
    for recording in "$RECORDINGS_DIR"/*.jfr; do
        if [ -f "$recording" ]; then
            name=$(basename "$recording" .jfr)
            echo -e "${CYAN}═══ $name ═══${NC}"
            echo ""

            echo -e "${YELLOW}CPU & Thread Summary:${NC}"
            jfr summary "$recording" 2>/dev/null | head -30 || true
            echo ""

            echo -e "${YELLOW}GC Events:${NC}"
            jfr print --events jdk.GCHeapSummary "$recording" 2>/dev/null | head -20 || echo "  No GC data"
            echo ""

            echo -e "${YELLOW}Top Methods (CPU):${NC}"
            jfr print --events jdk.ExecutionSample "$recording" 2>/dev/null | head -30 || echo "  No CPU samples"
            echo ""
        fi
    done

    log_success "Analysis complete!"
    echo ""
    echo "For detailed analysis, open recordings in:"
    echo "  - JDK Mission Control: jmc"
    echo "  - IntelliJ IDEA: File > Open > select .jfr file"
    echo ""
    echo "Recording locations:"
    echo "  - $RECORDINGS_DIR/reactive.jfr"
    echo "  - $RECORDINGS_DIR/vthreads.jfr"
}

cleanup() {
    log_header "Cleaning Up"
    cd "$PROJECT_DIR"
    docker compose --profile jfr down -v
    log_success "Cleanup complete!"
}

# Parse arguments
CLEANUP=false
ANALYZE_ONLY=false

while [[ $# -gt 0 ]]; do
    case $1 in
        -d|--duration)
            TEST_DURATION="$2"
            shift 2
            ;;
        -v|--vus)
            TEST_VUS="$2"
            shift 2
            ;;
        -c|--clean)
            CLEANUP=true
            shift
            ;;
        -a|--analyze)
            ANALYZE_ONLY=true
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "Unknown option: $1"
            usage
            exit 1
            ;;
    esac
done

# Main execution
echo ""
echo "╔═══════════════════════════════════════════════════════════════════════╗"
echo "║        HIVE JFR BENCHMARK: CPU, GC & Thread Profiling                 ║"
echo "╚═══════════════════════════════════════════════════════════════════════╝"

if [ "$ANALYZE_ONLY" = true ]; then
    analyze_recordings
    exit 0
fi

# Check k6
if ! command -v k6 &> /dev/null; then
    echo "Error: k6 is not installed. Install from: https://k6.io/docs/getting-started/installation/"
    exit 1
fi

start_jfr_services
run_load_test
stop_and_collect
analyze_recordings

if [ "$CLEANUP" = true ]; then
    cleanup
fi

log_success "JFR Benchmark complete!"
