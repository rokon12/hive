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

### 3.1 Components

| Component | Description |
|-----------|-------------|
| **Sensor Simulator** | Generates temperature readings for N thermostats at configurable intervals |
| **Ingestion Service** | Receives readings, validates, and coordinates storage + notification |
| **Store** | Persists readings to PostgreSQL |
| **Dashboard** | SSE endpoint streaming temperature updates to browsers |

### 3.2 Data Flow

```
Sensor → Ingestion Service → [Store + Dashboard SSE] → Browser
```

The ingestion service performs two concurrent operations for each reading: persisting to database and broadcasting to SSE subscribers. This fan-out pattern is where the concurrency models diverge most visibly.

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

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/readings` | Submit a temperature reading |
| GET | `/api/readings/{sensorId}` | Get latest reading for a sensor |
| GET | `/api/readings/history` | Query historical readings |
| GET | `/api/stream` | SSE stream of temperature updates |
| GET | `/api/status` | Aggregated building status |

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
- **Live Feed** - SSE stream console with connection status indicator
- **Dark Mode** - Toggle between light and dark themes
- **Keyboard Shortcuts** - `S` to send, `R` for random, `D` for dark mode
