package ca.bazlur.hive.vthreads.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Simple Circuit Breaker implementation for virtual threads.
 *
 * Compare with reactive version which requires:
 * - Resilience4j dependency
 * - CircuitBreakerConfig builder
 * - CircuitBreakerRegistry
 * - transformDeferred(CircuitBreakerOperator.of())
 *
 * This hand-rolled implementation is ~50 lines and immediately readable.
 * It provides the same core functionality without the library complexity.
 */
public class SimpleCircuitBreaker {
    private static final Logger log = LoggerFactory.getLogger(SimpleCircuitBreaker.class);

    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final String name;
    private final int failureThreshold;
    private final Duration openDuration;
    private final int halfOpenPermits;

    private final AtomicReference<State> state = new AtomicReference<>(State.CLOSED);
    private final AtomicInteger failureCount = new AtomicInteger(0);
    private final AtomicInteger halfOpenAttempts = new AtomicInteger(0);
    private volatile Instant openedAt = null;

    public SimpleCircuitBreaker(String name, int failureThreshold, Duration openDuration, int halfOpenPermits) {
        this.name = name;
        this.failureThreshold = failureThreshold;
        this.openDuration = openDuration;
        this.halfOpenPermits = halfOpenPermits;
    }

    public static SimpleCircuitBreaker create(String name) {
        return new SimpleCircuitBreaker(name, 5, Duration.ofSeconds(30), 3);
    }

    public <T> T execute(Supplier<T> action, Supplier<T> fallback) {
        if (!tryAcquire()) {
            log.debug("Circuit breaker {} is OPEN, using fallback", name);
            return fallback.get();
        }

        try {
            T result = action.get();
            onSuccess();
            return result;
        } catch (Exception e) {
            onFailure();
            log.warn("Circuit breaker {} recorded failure: {}", name, e.getMessage());
            return fallback.get();
        }
    }

    private boolean tryAcquire() {
        State current = state.get();

        switch (current) {
            case CLOSED -> {
                return true;
            }
            case OPEN -> {
                if (Instant.now().isAfter(openedAt.plus(openDuration))) {
                    if (state.compareAndSet(State.OPEN, State.HALF_OPEN)) {
                        halfOpenAttempts.set(0);
                        log.info("Circuit breaker {} transitioning to HALF_OPEN", name);
                    }
                    return tryAcquire();
                }
                return false;
            }
            case HALF_OPEN -> {
                return halfOpenAttempts.incrementAndGet() <= halfOpenPermits;
            }
        }
        return false;
    }

    private void onSuccess() {
        State current = state.get();
        if (current == State.HALF_OPEN) {
            if (state.compareAndSet(State.HALF_OPEN, State.CLOSED)) {
                failureCount.set(0);
                log.info("Circuit breaker {} transitioning to CLOSED", name);
            }
        } else if (current == State.CLOSED) {
            failureCount.set(0);
        }
    }

    private void onFailure() {
        State current = state.get();
        if (current == State.HALF_OPEN) {
            if (state.compareAndSet(State.HALF_OPEN, State.OPEN)) {
                openedAt = Instant.now();
                log.warn("Circuit breaker {} transitioning to OPEN from HALF_OPEN", name);
            }
        } else if (current == State.CLOSED) {
            if (failureCount.incrementAndGet() >= failureThreshold) {
                if (state.compareAndSet(State.CLOSED, State.OPEN)) {
                    openedAt = Instant.now();
                    log.warn("Circuit breaker {} transitioning to OPEN", name);
                }
            }
        }
    }

    public State getState() {
        return state.get();
    }
}
