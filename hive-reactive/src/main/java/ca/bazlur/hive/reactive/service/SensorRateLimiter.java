package ca.bazlur.hive.reactive.service;

import ca.bazlur.hive.reactive.exception.RateLimitExceededException;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Rate limiter per sensor using Resilience4j.
 *
 * Reactive complexity:
 * - RateLimiterRegistry for creating per-sensor rate limiters
 * - Mono.fromCallable() for wrapping blocking rate limit check
 * - Mono.error() for signaling rate limit exceeded
 * - ConcurrentHashMap for thread-safe limiter storage
 *
 * Compare with virtual threads version which uses a simple sliding window
 * with ConcurrentLinkedDeque (~30 lines of code).
 */
@Service
public class SensorRateLimiter {
    private static final Logger log = LoggerFactory.getLogger(SensorRateLimiter.class);
    private static final int REQUESTS_PER_MINUTE = 60;

    private final ConcurrentMap<String, RateLimiter> limiters = new ConcurrentHashMap<>();
    private final RateLimiterConfig config;

    public SensorRateLimiter() {
        this.config = RateLimiterConfig.custom()
                .limitRefreshPeriod(Duration.ofMinutes(1))
                .limitForPeriod(REQUESTS_PER_MINUTE)
                .timeoutDuration(Duration.ZERO)
                .build();
    }

    /**
     * Check if a request from a sensor is allowed.
     *
     * Reactive pattern: Returns Mono<Void> that completes if allowed,
     * or errors with RateLimitExceededException if rate limit exceeded.
     */
    public Mono<Void> checkLimit(String sensorId) {
        return Mono.fromCallable(() -> {
                    RateLimiter limiter = limiters.computeIfAbsent(sensorId, this::createLimiter);
                    return limiter.acquirePermission();
                })
                .flatMap(permitted -> {
                    if (permitted) {
                        return Mono.empty();
                    } else {
                        log.warn("Rate limit exceeded for sensor: {}", sensorId);
                        return Mono.error(new RateLimitExceededException(sensorId));
                    }
                });
    }

    private RateLimiter createLimiter(String sensorId) {
        return RateLimiter.of("sensor-" + sensorId, config);
    }

    public int getRemainingPermits(String sensorId) {
        RateLimiter limiter = limiters.get(sensorId);
        if (limiter == null) {
            return REQUESTS_PER_MINUTE;
        }
        return limiter.getMetrics().getAvailablePermissions();
    }
}
