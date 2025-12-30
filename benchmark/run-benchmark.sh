#!/bin/bash

set -e

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"

# Default values
TEST_TYPE="simple"
REACTIVE_URL="http://localhost:8081"
VTHREADS_URL="http://localhost:8082"

usage() {
    echo -e "${BLUE}Usage:${NC} $0 [OPTIONS]"
    echo ""
    echo "Options:"
    echo "  -t, --type      Test type: simple, full (default: simple)"
    echo "  -d, --docker    Run with Docker Compose (builds and starts containers)"
    echo "  -l, --local     Run against local services (default)"
    echo "  -c, --clean     Clean up Docker resources after test"
    echo "  -h, --help      Show this help message"
    echo ""
    echo "Examples:"
    echo "  $0 -t simple -l    # Quick test against local services"
    echo "  $0 -t full -d      # Full benchmark in Docker containers"
    echo "  $0 -d -c           # Docker test with cleanup"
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

log_error() {
    echo -e "${RED}[ERROR]${NC} $1"
}

check_k6() {
    if ! command -v k6 &> /dev/null; then
        log_error "k6 is not installed. Install it from: https://k6.io/docs/getting-started/installation/"
        echo ""
        echo "Quick install:"
        echo "  macOS:  brew install k6"
        echo "  Linux:  sudo snap install k6"
        echo "  Docker: docker run --rm -i grafana/k6 run - <script.js"
        exit 1
    fi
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
    log_error "$name did not become ready in time"
    return 1
}

start_docker() {
    log_info "Building and starting Docker containers..."
    cd "$PROJECT_DIR"

    # Build images
    docker compose build --quiet

    # Start services
    docker compose up -d postgres hive-reactive hive-vthreads

    # Wait for services
    wait_for_service "$REACTIVE_URL" "hive-reactive"
    wait_for_service "$VTHREADS_URL" "hive-vthreads"

    log_success "All services are running!"
}

stop_docker() {
    log_info "Stopping Docker containers..."
    cd "$PROJECT_DIR"
    docker compose down -v
    log_success "Docker containers stopped and volumes removed"
}

run_benchmark() {
    local script_name
    case $TEST_TYPE in
        simple)
            script_name="simple-test.js"
            ;;
        full)
            script_name="k6-script.js"
            ;;
        *)
            log_error "Unknown test type: $TEST_TYPE"
            exit 1
            ;;
    esac

    log_info "Running $TEST_TYPE benchmark..."
    echo ""
    echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
    echo "  Reactive:       $REACTIVE_URL"
    echo "  Virtual Threads: $VTHREADS_URL"
    echo "  Test Script:    $script_name"
    echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
    echo ""

    k6 run \
        -e REACTIVE_URL="$REACTIVE_URL" \
        -e VTHREADS_URL="$VTHREADS_URL" \
        "$SCRIPT_DIR/$script_name"
}

# Parse arguments
USE_DOCKER=false
CLEANUP=false

while [[ $# -gt 0 ]]; do
    case $1 in
        -t|--type)
            TEST_TYPE="$2"
            shift 2
            ;;
        -d|--docker)
            USE_DOCKER=true
            shift
            ;;
        -l|--local)
            USE_DOCKER=false
            shift
            ;;
        -c|--clean)
            CLEANUP=true
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            log_error "Unknown option: $1"
            usage
            exit 1
            ;;
    esac
done

# Main execution
echo ""
echo "╔═══════════════════════════════════════════════════════════════════════╗"
echo "║           HIVE BENCHMARK: Reactive vs Virtual Threads                 ║"
echo "╚═══════════════════════════════════════════════════════════════════════╝"
echo ""

check_k6

if [ "$USE_DOCKER" = true ]; then
    start_docker
fi

# Run the benchmark
run_benchmark

# Cleanup if requested
if [ "$CLEANUP" = true ] && [ "$USE_DOCKER" = true ]; then
    stop_docker
fi

log_success "Benchmark complete!"
