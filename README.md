# HIVE

**Thermostat Monitoring Demo**
*Reactive vs Virtual Threads Comparison*

---

## 1. Purpose

This demo application compares two approaches to building the same concurrent system:

- **Reactive Stack:** Spring WebFlux with Project Reactor
- **Virtual Threads Stack:** Spring Boot 3.5 with Java 25 Virtual Threads and Structured Concurrency

The goal is to demonstrate that virtual threads achieve the same scalability as reactive programming but with significantly simpler, more readable code.

---

## 2. Demo Scenario

A building with multiple thermostats reporting temperature readings. The system must:

1. Collect temperature readings from multiple sensors concurrently
2. Persist readings to a PostgreSQL database
3. Push real-time updates to connected browser dashboards via SSE
4. Handle many concurrent connections without blocking threads

---

## 3. Architecture

Both implementations share the same logical architecture — only the concurrency model differs.

### 3.1 High-Level Architecture

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                              HIVE ARCHITECTURE                               │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│   ┌──────────┐  ┌──────────┐  ┌──────────┐                                  │
│   │ Sensor   │  │ Sensor   │  │ Sensor   │    Temperature                   │
│   │  T-1     │  │  T-2     │  │  T-N     │    Readings                      │
│   └────┬─────┘  └────┬─────┘  └────┬─────┘                                  │
│        │             │             │                                         │
│        └─────────────┼─────────────┘                                         │
│                      ▼                                                       │
│   ┌─────────────────────────────────────────────────────────────────────┐   │
│   │                     REST API  (POST /api/readings)                   │   │
│   └─────────────────────────────────┬───────────────────────────────────┘   │
│                                     ▼                                        │
│   ┌─────────────────────────────────────────────────────────────────────┐   │
│   │                        INGESTION SERVICE                             │   │
│   │  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐  ┌────────────┐  │   │
│   │  │ Rate Limit  │→ │   Weather   │→ │   Alert     │→ │ Aggregation│  │   │
│   │  │   Check     │  │   Fetch     │  │   Check     │  │   Update   │  │   │
│   │  └─────────────┘  └─────────────┘  └─────────────┘  └────────────┘  │   │
│   └───────────┬─────────────────────────────────┬───────────────────────┘   │
│               │                                 │                            │
│       ┌───────┴───────┐                 ┌───────┴───────┐                   │
│       ▼               ▼                 ▼               ▼                   │
│   ┌───────┐     ┌───────────┐     ┌───────────┐   ┌───────────┐            │
│   │ Store │     │  SSE      │     │  Alert    │   │  Weather  │            │
│   │ (DB)  │     │ Broadcast │     │ Broadcast │   │  Service  │            │
│   └───┬───┘     └─────┬─────┘     └─────┬─────┘   └───────────┘            │
│       │               │                 │                                    │
│       ▼               ▼                 ▼                                    │
│   ┌───────┐     ┌───────────────────────────┐                               │
│   │Postgre│     │      Browser Dashboard     │                               │
│   │  SQL  │     │  ┌─────┐ ┌─────┐ ┌─────┐  │                               │
│   └───────┘     │  │Live │ │Alert│ │Trend│  │                               │
│                 │  │Feed │ │Panel│ │Chart│  │                               │
│                 │  └─────┘ └─────┘ └─────┘  │                               │
│                 └───────────────────────────┘                               │
│                                                                              │
└─────────────────────────────────────────────────────────────────────────────┘
```

### 3.2 Request Processing Flow

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                          REQUEST PROCESSING PIPELINE                         │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│  POST /api/readings                                                          │
│         │                                                                    │
│         ▼                                                                    │
│  ┌──────────────┐    exceeded    ┌─────────────┐                            │
│  │  Rate Limit  │───────────────→│ 429 Error   │                            │
│  │    Check     │                └─────────────┘                            │
│  └──────┬───────┘                                                            │
│         │ pass                                                               │
│         ▼                                                                    │
│  ┌──────────────────────────────────────────────────────────┐               │
│  │              PARALLEL OPERATIONS (Fan-out)                │               │
│  │  ┌────────────────┐  ┌────────────────┐  ┌─────────────┐ │               │
│  │  │  Save to DB    │  │ SSE Broadcast  │  │Fetch Weather│ │               │
│  │  │  (Repository)  │  │ (Subscribers)  │  │  (Retry 3x) │ │               │
│  │  └────────────────┘  └────────────────┘  └─────────────┘ │               │
│  └──────────────────────────────────────────────────────────┘               │
│         │                                                                    │
│         ▼                                                                    │
│  ┌──────────────┐                                                            │
│  │ Compute Delta│  (indoor - outdoor temperature)                           │
│  └──────┬───────┘                                                            │
│         ▼                                                                    │
│  ┌──────────────┐    threshold    ┌─────────────────┐                       │
│  │ Alert Check  │────exceeded────→│ Trigger Alert   │                       │
│  │ (Thresholds) │                 │ + SSE Broadcast │                       │
│  └──────┬───────┘                 └─────────────────┘                       │
│         │                                                                    │
│         ▼                                                                    │
│  ┌──────────────┐                                                            │
│  │   Response   │  ProcessingResult { reading, weather, delta, alert? }     │
│  └──────────────┘                                                            │
│                                                                              │
└─────────────────────────────────────────────────────────────────────────────┘
```

### 3.3 Reactive vs Virtual Threads Comparison

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                    CONCURRENCY MODEL COMPARISON                              │
├──────────────────────────────────┬──────────────────────────────────────────┤
│        REACTIVE (WebFlux)        │       VIRTUAL THREADS (Loom)             │
├──────────────────────────────────┼──────────────────────────────────────────┤
│                                  │                                          │
│  Mono.zip(                       │  try (var scope = StructuredTaskScope    │
│      repository.save(r),         │                        .open()) {        │
│      broadcaster.broadcast(r),   │      scope.fork(() -> repo.save(r));     │
│      weatherService.fetch(loc)   │      scope.fork(() -> broadcast(r));     │
│  ).flatMap(tuple -> {            │      scope.fork(() -> weather(loc));     │
│      // process results          │      scope.join();                       │
│  }).onErrorResume(ex -> {        │      // results ready                    │
│      // handle error             │  } catch (Exception e) {                 │
│  });                             │      // handle error                     │
│                                  │  }                                       │
│                                  │                                          │
├──────────────────────────────────┼──────────────────────────────────────────┤
│  ┌──────────────────────────┐    │  ┌──────────────────────────┐            │
│  │ Event Loop (Non-blocking)│    │  │ Virtual Thread per Task  │            │
│  │                          │    │  │                          │            │
│  │   ┌───┐ ┌───┐ ┌───┐     │    │  │   ┌───┐ ┌───┐ ┌───┐     │            │
│  │   │ T │ │ T │ │ T │     │    │  │   │VT1│ │VT2│ │VT3│     │            │
│  │   └─┬─┘ └─┬─┘ └─┬─┘     │    │  │   └─┬─┘ └─┬─┘ └─┬─┘     │            │
│  │     └─────┼─────┘       │    │  │     │     │     │       │            │
│  │           ▼             │    │  │     ▼     ▼     ▼       │            │
│  │   ┌─────────────┐       │    │  │   (each can block)      │            │
│  │   │  Scheduler  │       │    │  │   (cheap to create)     │            │
│  │   └─────────────┘       │    │  │   (normal stack trace)  │            │
│  └──────────────────────────┘    │  └──────────────────────────┘            │
│                                  │                                          │
│  Operators: flatMap, zip,        │  Keywords: try, catch, for,              │
│  retryWhen, onErrorResume        │  while, if/else, return                  │
│                                  │                                          │
└──────────────────────────────────┴──────────────────────────────────────────┘
```

### 3.4 Component Details

| Component | Description |
|-----------|-------------|
| **Sensor Simulator** | Generates temperature readings for N thermostats at configurable intervals |
| **Ingestion Service** | Receives readings, validates, and coordinates storage + notification |
| **Weather Service** | Fetches outdoor temperature with retry logic and circuit breaker |
| **Alert Service** | Checks thresholds (min/max temp, outdoor delta) and triggers alerts |
| **Rate Limiter** | Limits readings per sensor per minute (sliding window) |
| **Aggregation Service** | Computes rolling averages and hourly statistics |
| **SSE Broadcaster** | Pushes real-time updates to connected browser dashboards |
| **Store** | Persists readings, alerts, and aggregations to PostgreSQL |

### 3.5 Database Schema

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                              DATABASE SCHEMA                                 │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│  ┌─────────────────────┐       ┌─────────────────────┐                      │
│  │      readings       │       │  sensor_thresholds  │                      │
│  ├─────────────────────┤       ├─────────────────────┤                      │
│  │ id: BIGSERIAL PK    │       │ id: BIGSERIAL PK    │                      │
│  │ sensor_id: TEXT     │       │ sensor_id: TEXT UQ  │                      │
│  │ temperature: DOUBLE │       │ min_temp: DOUBLE    │                      │
│  │ timestamp: TIMESTAMPTZ      │ max_temp: DOUBLE    │                      │
│  └─────────────────────┘       │ max_outdoor_delta   │                      │
│           │                    └─────────────────────┘                      │
│           │                              │                                   │
│           ▼                              ▼                                   │
│  ┌─────────────────────┐       ┌─────────────────────┐                      │
│  │       alerts        │       │    hourly_stats     │                      │
│  ├─────────────────────┤       ├─────────────────────┤                      │
│  │ id: BIGSERIAL PK    │       │ id: BIGSERIAL PK    │                      │
│  │ sensor_id: TEXT     │       │ sensor_id: TEXT     │                      │
│  │ alert_type: TEXT    │       │ hour_start: TIMESTAMPTZ                    │
│  │ actual_value: DOUBLE│       │ avg_temp: DOUBLE    │                      │
│  │ threshold_value     │       │ min_temp: DOUBLE    │                      │
│  │ outdoor_temp: DOUBLE│       │ max_temp: DOUBLE    │                      │
│  │ triggered_at        │       │ reading_count: INT  │                      │
│  │ acknowledged: BOOL  │       └─────────────────────┘                      │
│  └─────────────────────┘                                                     │
│                                                                              │
└─────────────────────────────────────────────────────────────────────────────┘
```

---

## 4. Code Comparison

The following examples illustrate how the same operations look in each approach.

### 4.1 Ingestion: Fan-out to Store + Notify

**Reactive (WebFlux + Reactor):**

```java
public Mono<Void> process(TemperatureReading reading) {
    return Mono.when(
            repository.save(reading),
            broadcaster.broadcast(reading)
    ).then();
}
```

**Virtual Threads + Structured Concurrency (Java 25):**

```java
public void process(TemperatureReading reading) throws Exception {
    try (var scope = StructuredTaskScope.open()) {
        scope.fork(() -> repository.save(reading));
        scope.fork(() -> broadcaster.broadcast(reading));
        scope.join();
    }
}
```

### 4.2 Aggregating Sensor Readings

**Reactive:**

```java
public Mono<BuildingStatus> status() {
    return repository.latestSnapshot()
        .collectList()
        .map(this::aggregate);
}
```

**Virtual Threads:**

```java
public BuildingStatus status() {
    return aggregate(repository.latestSnapshot());
}
```

### 4.3 SSE Streaming with Heartbeats

**Reactive:**

```java
@GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public Flux<ServerSentEvent<TemperatureReading>> stream() {
    // Heartbeat every 15 seconds to keep connection alive
    Flux<ServerSentEvent<TemperatureReading>> heartbeat = Flux.interval(Duration.ofSeconds(15))
            .map(tick -> ServerSentEvent.<TemperatureReading>builder()
                    .comment("heartbeat")
                    .build());

    // Actual data stream
    Flux<ServerSentEvent<TemperatureReading>> data = broadcaster.flux()
            .map(reading -> ServerSentEvent.<TemperatureReading>builder(reading).build());

    return Flux.merge(heartbeat, data);
}
```

**Virtual Threads (Spring MVC + SseEmitter):**

```java
@GetMapping("/stream")
public SseEmitter stream() {
    SseEmitter emitter = new SseEmitter(0L); // No timeout
    subscribers.add(emitter);
    emitter.onCompletion(() -> subscribers.remove(emitter));
    emitter.onTimeout(() -> subscribers.remove(emitter));
    emitter.onError(e -> subscribers.remove(emitter));
    return emitter;
}

// Scheduled heartbeat to keep connections alive
@Scheduled(fixedRate = 15000)
public void sendHeartbeat() {
    for (SseEmitter emitter : subscribers) {
        try {
            emitter.send(SseEmitter.event().comment("heartbeat"));
        } catch (IOException ex) {
            subscribers.remove(emitter);
        }
    }
}
```

---

## 5. Complexity Comparison

| Aspect | Reactive | Virtual Threads |
|--------|----------|-----------------|
| **Code Style** | Declarative chains | Imperative, sequential |
| **Learning Curve** | Steep (Mono, Flux, operators) | Minimal (standard Java) |
| **Debugging** | Complex stack traces | Normal stack traces |
| **Error Handling** | onErrorResume, onErrorMap | try-catch blocks |
| **Testing** | StepVerifier required | Standard JUnit |
| **Blocking Calls** | Forbidden (breaks model) | Allowed (threads are cheap) |
| **Backpressure** | Built-in | Manual (queues, semaphores) |
| **Thread Context** | Context API (complex) | ScopedValues (simple) |

---

## 6. Technology Stack

### 6.1 Reactive Version

- Java 25
- Spring Boot 3.5.0 with WebFlux
- Project Reactor
- R2DBC + PostgreSQL
- Reactor Netty

### 6.2 Virtual Threads Version

- Java 25
- Spring Boot 3.5.0 with Web MVC
- Virtual Threads (`spring.threads.virtual.enabled=true`)
- Structured Concurrency (JEP 480 - Finalized)
- JDBC + PostgreSQL
- Tomcat with virtual thread executor

### 6.3 Shared

- PostgreSQL 16
- Docker Compose for local setup
- Rich HTML/JS dashboard with:
  - Dark mode toggle
  - Toast notifications
  - Real-time sparkline charts
  - SSE connection status indicator
  - Keyboard shortcuts

---

## 7. API Endpoints

Both implementations expose identical APIs:

### 7.1 Temperature Readings

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/readings` | Submit a temperature reading (returns ProcessingResult with weather) |
| GET | `/api/readings/{sensorId}` | Get latest reading for a sensor |
| GET | `/api/readings/history` | Query historical readings |
| GET | `/api/stream` | SSE stream of temperature updates |
| GET | `/api/status` | Aggregated building status |

### 7.2 Alerts

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/alerts` | Get recent alerts (default limit: 50) |
| GET | `/api/alerts/unacknowledged` | Get unacknowledged alerts |
| GET | `/api/alerts/stream` | SSE stream of real-time alerts |
| POST | `/api/alerts/{id}/acknowledge` | Acknowledge an alert |

### 7.3 Aggregations

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/aggregates` | Get rolling aggregates for all sensors |
| GET | `/api/aggregates/{sensorId}` | Get rolling aggregate for a specific sensor |

---

## 8. Demo Flow

1. **Show reactive implementation:** Walk through code, highlight Mono.when, Flux chains, R2DBC
2. **Show virtual threads implementation:** Same functionality with StructuredTaskScope, blocking calls, try-catch
3. **Run both side-by-side:** Same load, same PostgreSQL, same dashboard
4. **Compare metrics:** Throughput, latency, memory footprint
5. **Debugging comparison:** Trigger an exception, compare stack traces

---

## 9. Key Takeaways

- Virtual threads provide reactive-level scalability with imperative simplicity
- Structured concurrency brings clear ownership and cancellation semantics
- Reactive still valuable for: backpressure-critical systems, existing reactive codebases, streaming DSLs
- For most CRUD/IO applications, virtual threads are now the simpler choice
- Migration path: existing blocking code gets "free" scalability with virtual threads

---

## 10. Running the Demo

### Prerequisites

- Java 25
- Docker (for PostgreSQL)
- Maven

### Start PostgreSQL

```bash
docker compose up -d
```

### Run Reactive Version (port 8080)

```bash
mvn spring-boot:run -pl hive-reactive
```

### Run Virtual Threads Version (port 8081)

```bash
mvn spring-boot:run -pl hive-vthreads
```

### Access Dashboards

- Reactive: http://localhost:8080
- Virtual Threads: http://localhost:8081

---

## 11. Dashboard Preview

![Hive Console Dashboard](dashboard.png)

The dashboard features:
- **Control Deck** - Send temperature readings manually or generate random data
- **Live Metrics** - Real-time KPIs with animated thermometer visualization
- **Trend Chart** - Sparkline showing recent temperature readings
- **History Table** - Scrollable list of recent readings with color-coded sensors
- **Alerts Panel** - Real-time alert notifications with color-coded severity (high temp, low temp, abnormal delta)
- **Weather Comparison** - Indoor vs outdoor temperature with delta indicator
- **Live Feed** - SSE stream console with connection status indicator
- **Dark Mode** - Toggle between light and dark themes
- **Keyboard Shortcuts** - `S` to send, `R` for random, `D` for dark mode

---

## 12. Resilience Patterns

Both implementations include resilience patterns with different approaches:

### 12.1 Circuit Breaker

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                          CIRCUIT BREAKER PATTERN                             │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│   CLOSED ──────────────────► OPEN ──────────────────► HALF-OPEN             │
│     │      (failure threshold     (wait duration        │                   │
│     │         exceeded)            expires)             │                   │
│     │                                                   │                   │
│     │◄──────────────────────────────────────────────────┘                   │
│              (success in half-open)                                          │
│                                                                              │
├──────────────────────────────────┬──────────────────────────────────────────┤
│           REACTIVE               │          VIRTUAL THREADS                 │
├──────────────────────────────────┼──────────────────────────────────────────┤
│  Resilience4j + CircuitBreaker   │  Resilience4j + simple try-catch:        │
│  Operator:                       │                                          │
│                                  │  try {                                   │
│  .transformDeferred(             │    return circuitBreaker                 │
│    CircuitBreakerOperator.of(cb) │      .executeSupplier(() -> fetch());    │
│  )                               │  } catch (CallNotPermittedException e) { │
│                                  │    return fallback();                    │
│  Wraps reactive chain in         │  }                                       │
│  circuit breaker operator        │                                          │
│                                  │  Same library, simpler usage pattern     │
└──────────────────────────────────┴──────────────────────────────────────────┘
```

### 12.2 Rate Limiting

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                           RATE LIMITING PATTERN                              │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│   Sliding Window: 10 requests per sensor per minute                         │
│                                                                              │
│   Time ────────────────────────────────────────────────────────────►        │
│        │←─────────── 1 minute window ───────────►│                          │
│        ▼                                          ▼                          │
│   ┌────┬────┬────┬────┬────┬────┬────┬────┬────┬────┐                       │
│   │ R1 │ R2 │ R3 │ R4 │ R5 │ R6 │ R7 │ R8 │ R9 │R10 │ ← R11 rejected (429) │
│   └────┴────┴────┴────┴────┴────┴────┴────┴────┴────┘                       │
│                                                                              │
├──────────────────────────────────┬──────────────────────────────────────────┤
│           REACTIVE               │          VIRTUAL THREADS                 │
├──────────────────────────────────┼──────────────────────────────────────────┤
│  Resilience4j RateLimiter or     │  ConcurrentLinkedDeque with              │
│  custom Sink-based limiter       │  timestamp sliding window                │
│                                  │                                          │
│  Complex buffer management       │  Simple checkLimit() method              │
│  with backpressure handling      │  throws RateLimitExceededException       │
└──────────────────────────────────┴──────────────────────────────────────────┘
```

### 12.3 Retry with Backoff

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                         RETRY WITH EXPONENTIAL BACKOFF                       │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│   Attempt 1 ──► Fail ──► Wait 200ms ──► Attempt 2 ──► Fail ──► Wait 400ms   │
│                                                                              │
│   ──► Attempt 3 ──► Fail ──► Wait 800ms ──► Attempt 4 ──► Success!          │
│                                                                              │
├──────────────────────────────────┬──────────────────────────────────────────┤
│           REACTIVE               │          VIRTUAL THREADS                 │
├──────────────────────────────────┼──────────────────────────────────────────┤
│  .retryWhen(Retry.backoff(       │  for (int i = 0; i < MAX; i++) {         │
│      3, Duration.ofMillis(200)   │      try {                               │
│  ).maxBackoff(Duration.ofSecs(2))│          return fetch();                 │
│  .filter(ex -> isRetryable(ex))) │      } catch (Exception e) {             │
│                                  │          Thread.sleep(delay);            │
│                                  │          delay = Math.min(delay*2, max); │
│                                  │      }                                   │
│                                  │  }                                       │
└──────────────────────────────────┴──────────────────────────────────────────┘
```

---

## 13. Project Structure

```
hive/
├── hive-reactive/                 # Spring WebFlux + R2DBC
│   └── src/main/java/.../
│       ├── controller/            # REST + SSE endpoints
│       ├── service/               # Business logic with Mono/Flux
│       ├── repository/            # R2DBC repositories
│       ├── model/                 # Domain records
│       ├── config/                # WebClient, Resilience4j
│       └── exception/             # Custom exceptions
│
├── hive-vthreads/                 # Spring MVC + Virtual Threads
│   └── src/main/java/.../
│       ├── controller/            # REST + SSE endpoints
│       ├── service/               # Business logic with StructuredTaskScope
│       ├── repository/            # JDBC repositories
│       ├── model/                 # Domain records
│       ├── config/                # Resilience4j config
│       └── exception/             # Custom exceptions
│
├── benchmark/                     # Load testing scripts
│   ├── k6-script.js               # Full benchmark scenarios
│   ├── simple-test.js             # Quick comparison test
│   └── run-benchmark.sh           # Benchmark runner
│
├── docker-compose.yml             # Full stack setup
└── README.md                      # This file
```

---

## 14. Benchmarking

### Prerequisites

- Docker and Docker Compose
- k6 load testing tool (`brew install k6` on macOS)

### Quick Start

```bash
# 1. Start all services with Docker
docker compose up -d

# 2. Wait for services to be healthy
docker compose ps

# 3. Run quick benchmark
./benchmark/run-benchmark.sh -t simple

# 4. Run full benchmark suite
./benchmark/run-benchmark.sh -t full
```

### Docker Compose Services

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         DOCKER COMPOSE STACK                             │
├─────────────────────────────────────────────────────────────────────────┤
│                                                                          │
│   ┌──────────────┐     ┌──────────────┐     ┌──────────────┐            │
│   │              │────►│ hive-reactive │────►│              │            │
│   │     k6       │     │   :8081      │     │  PostgreSQL  │            │
│   │  Load Tester │     │  (2 CPU/512M)│     │    :5432     │            │
│   │              │     └──────────────┘     │              │            │
│   │              │     ┌──────────────┐     │              │            │
│   │              │────►│ hive-vthreads │────►│              │            │
│   └──────────────┘     │   :8082      │     └──────────────┘            │
│                        │  (2 CPU/512M)│                                  │
│                        └──────────────┘                                  │
│                                                                          │
│   Same resource limits ensure fair comparison                           │
└─────────────────────────────────────────────────────────────────────────┘
```

### Benchmark Scenarios

| Scenario | Description | Duration |
|----------|-------------|----------|
| Warmup | JVM warmup with light load | 30s |
| Throughput | Ramp from 0→200 VUs | 3min |
| Latency | Constant 100 req/s | 2min |
| Spike | Sudden burst to 500 VUs | 1min |

### Running Benchmarks

```bash
# Quick test (50 seconds)
./benchmark/run-benchmark.sh -t simple

# Full benchmark suite (~8 minutes)
./benchmark/run-benchmark.sh -t full

# With Docker (builds and starts containers)
./benchmark/run-benchmark.sh -t simple -d

# Docker with cleanup after test
./benchmark/run-benchmark.sh -t full -d -c
```

### Manual k6 Commands

```bash
# Run against local services
k6 run -e REACTIVE_URL=http://localhost:8081 \
       -e VTHREADS_URL=http://localhost:8082 \
       benchmark/simple-test.js

# Run inside Docker network
docker compose run --rm k6 run /scripts/simple-test.js
```

### Benchmark Results

Full benchmark with 500 concurrent users, 7+ minutes runtime:

```
┌─────────────────────────────────────────────────────────────────┐
│               BENCHMARK RESULTS SUMMARY                         │
├─────────────────────────────────────────────────────────────────┤
│  Total Requests: 72,766          Error Rate: 0.00%              │
├─────────────────────────────────────────────────────────────────┤
│  Metric          Reactive        VThreads       Winner          │
├─────────────────────────────────────────────────────────────────┤
│  P95              4,866ms         1,009ms       VThreads (4.8x) │
│  AVG              1,035ms           416ms       VThreads (2.5x) │
└─────────────────────────────────────────────────────────────────┘
```

### Key Findings

| Aspect | Reactive (WebFlux) | Virtual Threads | Winner |
|--------|-------------------|-----------------|--------|
| **P95 Latency** | 4,866ms | 1,009ms | VThreads (4.8x faster) |
| **Avg Latency** | 1,035ms | 416ms | VThreads (2.5x faster) |
| **Under Spike (500 VUs)** | Degrades significantly | Stays stable | VThreads |
| **Code Complexity** | Operator chains | Simple try-catch | VThreads |
| **Error Rate** | 0% | 0% | Tie |

### Why Virtual Threads Wins

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                    EXECUTION MODEL COMPARISON                                │
├──────────────────────────────────┬──────────────────────────────────────────┤
│           REACTIVE               │          VIRTUAL THREADS                 │
├──────────────────────────────────┼──────────────────────────────────────────┤
│                                  │                                          │
│  Mono.defer()                    │  try {                                   │
│    .flatMap(x -> ...)            │      WeatherData w = fetch();            │
│    .retryWhen(Retry.backoff())   │      for (int i=0; i<3; i++) {           │
│    .timeout(Duration.of...)      │          try { return call(); }          │
│    .transformDeferred(cb)        │          catch (e) { sleep(delay); }     │
│    .onErrorResume(...)           │      }                                   │
│                                  │  } catch (Exception e) {                 │
│  ↓                               │      return fallback();                  │
│  Complex operator scheduling     │  }                                       │
│  Context switches between ops    │                                          │
│  Callback overhead               │  ↓                                       │
│                                  │  Direct stack-based execution            │
│                                  │  OS-level thread scheduling              │
│                                  │  No operator chain overhead              │
│                                  │                                          │
└──────────────────────────────────┴──────────────────────────────────────────┘
```

**Virtual Threads advantages under high load:**
1. **No operator chain overhead** - Direct method calls vs reactive operator scheduling
2. **Better memory locality** - Stack-based execution vs scattered heap allocations
3. **Simpler context switching** - JVM-managed lightweight threads vs reactive context propagation
4. **Linear scalability** - Handles 500 concurrent users without degradation

### JFR Profiling (CPU, GC, Threads)

Run benchmarks with Java Flight Recorder to capture detailed JVM metrics:

```bash
# Run JFR benchmark (60 seconds, 50 VUs)
./benchmark/run-jfr-benchmark.sh

# Custom duration and load
./benchmark/run-jfr-benchmark.sh -d 120s -v 100

# Analyze existing recordings
./benchmark/run-jfr-benchmark.sh -a

# Run with cleanup
./benchmark/run-jfr-benchmark.sh -c
```

**What JFR Captures:**
- CPU usage and hot methods
- GC activity (pause times, heap usage)
- Thread states and contention
- Memory allocation rates
- I/O operations

**Viewing JFR Recordings:**
```bash
# Command line summary
jfr summary benchmark/recordings/reactive.jfr
jfr summary benchmark/recordings/vthreads.jfr

# Or open in GUI tools:
# - JDK Mission Control: jmc
# - IntelliJ IDEA: File > Open > select .jfr file
```

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                         JFR PROFILING SETUP                                  │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│   ┌──────────────┐     ┌─────────────────────┐     ┌──────────────────────┐ │
│   │              │     │  hive-reactive-jfr  │     │                      │ │
│   │     k6       │────►│  + JFR Recording    │────►│  reactive.jfr        │ │
│   │  Load Test   │     │  :8081              │     │                      │ │
│   │              │     ├─────────────────────┤     ├──────────────────────┤ │
│   │              │     │  hive-vthreads-jfr  │     │                      │ │
│   │              │────►│  + JFR Recording    │────►│  vthreads.jfr        │ │
│   └──────────────┘     │  :8082              │     │                      │ │
│                        └─────────────────────┘     └──────────────────────┘ │
│                                                              │              │
│                                                              ▼              │
│                                                     ┌──────────────────┐   │
│                                                     │  JDK Mission     │   │
│                                                     │  Control / jfr   │   │
│                                                     │  CLI / IntelliJ  │   │
│                                                     └──────────────────┘   │
│                                                                              │
└─────────────────────────────────────────────────────────────────────────────┘
```

### JFR Analysis Results

Comparison of JFR recordings from both implementations under identical load:

| Metric | Reactive | VThreads | Difference |
|--------|----------|----------|------------|
| **Recording Size** | 7.0 MB | 4.0 MB | Reactive 75% larger |
| **JavaExceptionThrow** | 16,922 | 1,484 | **Reactive 11x more** |
| **ObjectAllocationSample** | 7,969 | 4,181 | Reactive 90% more |
| **GarbageCollection** | 70 | 57 | Reactive 23% more |
| **GCPhaseParallel** | 4,502 | 3,523 | Reactive 28% more |
| **ExecutionSample** | 736 | 410 | Reactive 80% more |

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                         JFR ANALYSIS SUMMARY                                 │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│  1. EXCEPTIONS: Reactive throws 11x more exceptions (16,922 vs 1,484)       │
│     → Reactive operators use exceptions for flow control                    │
│     → VThreads uses simple try-catch, fewer exceptions                      │
│                                                                              │
│  2. MEMORY: Reactive allocates 90% more objects                             │
│     → Mono/Flux operators create intermediate objects                       │
│     → VThreads has direct method calls, fewer allocations                   │
│                                                                              │
│  3. GC: Reactive has 23% more garbage collections                           │
│     → More allocations = more GC pressure                                   │
│                                                                              │
│  4. THREADING: Different models                                             │
│     → Reactive: ThreadPark (event loop, non-blocking)                       │
│     → VThreads: ThreadSleep + SocketRead (blocking I/O on virtual threads) │
│                                                                              │
│  5. CPU: Reactive has 80% more execution samples                            │
│     → More overhead from operator chains                                    │
│                                                                              │
└─────────────────────────────────────────────────────────────────────────────┘
```

---

## 15. Benchmark Constraints & Considerations

### Test Environment

| Parameter | Value |
|-----------|-------|
| CPU per container | 2 cores |
| Memory per container | 512 MB |
| Database | PostgreSQL 16 (shared) |
| JVM | Eclipse Temurin 25 |
| GC | G1GC (default) |
| Load tool | k6 |

### What This Benchmark Tests

- **I/O-bound workload** with simulated external service delays (100-500ms)
- **High concurrency** up to 500 virtual users
- **Mixed operations**: POST readings, GET status, GET history
- **Resilience patterns**: Circuit breaker, retry with backoff

### Constraints & Caveats

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                              IMPORTANT CAVEATS                               │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                              │
│  1. I/O-BOUND WORKLOAD                                                      │
│     This benchmark is I/O-heavy (weather service delays). Results may       │
│     differ for CPU-bound workloads where reactive's non-blocking model      │
│     could show different characteristics.                                   │
│                                                                              │
│  2. SIMULATED DELAYS                                                        │
│     Weather service uses Thread.sleep() / Mono.delay() to simulate          │
│     network latency. Real network I/O may behave differently.               │
│                                                                              │
│  3. CONTAINER RESOURCES                                                     │
│     Tests run with 2 CPU / 512MB limits. Results may vary with different   │
│     resource allocations or bare-metal deployments.                         │
│                                                                              │
│  4. SINGLE DATABASE                                                         │
│     Both services share one PostgreSQL instance. In production, database   │
│     could become the bottleneck before application differences emerge.      │
│                                                                              │
│  5. JVM WARMUP                                                              │
│     Benchmark includes 30s warmup, but JIT compilation may still affect    │
│     early measurements. Longer tests show more stable results.              │
│                                                                              │
│  6. VIRTUAL THREADS MATURITY                                                │
│     Virtual threads (Project Loom) are relatively new. Performance          │
│     characteristics may evolve with future JVM versions.                    │
│                                                                              │
│  7. REACTIVE OPTIMIZATION                                                   │
│     Reactive code could potentially be optimized further. This benchmark   │
│     compares "typical" implementations, not highly-tuned versions.          │
│                                                                              │
└─────────────────────────────────────────────────────────────────────────────┘
```

### When to Choose Each Approach

| Use Case | Recommended | Reason |
|----------|-------------|--------|
| **I/O-bound services** | Virtual Threads | Simpler code, better performance |
| **High concurrency APIs** | Virtual Threads | Linear scalability, less overhead |
| **Streaming/real-time** | Reactive | Built-in backpressure, Flux operators |
| **Event-driven systems** | Reactive | Natural fit for event streams |
| **Team familiarity** | Depends | Reactive has steeper learning curve |
| **Debugging ease** | Virtual Threads | Stack traces are readable |
| **Existing reactive codebase** | Reactive | Migration cost may not be worth it |

### Conclusion

For **typical I/O-bound microservices**, Virtual Threads offers:
- **2.5-5x better latency** under high load
- **90% less object allocation**
- **11x fewer exceptions**
- **Dramatically simpler code**

Reactive programming remains valuable for **streaming scenarios** and **backpressure-sensitive** applications, but for request-response APIs, Virtual Threads provides better performance with significantly simpler code.
