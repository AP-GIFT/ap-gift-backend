package com.apgift.common.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Shared in-memory sliding-window rate limiter (single application instance). Keys are
 * grouped by bucket, for example ("login-ip", "203.0.113.5"). Limits reset on restart;
 * if the API is ever run on several instances, replace this with a shared store.
 */
@Component
public class RateLimiter {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final Map<String, Deque<Instant>> hits = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** Records one hit, or throws when {@code max} hits already happened within {@code window}. */
    public void consume(String bucket, String key, int max, Duration window, String code, String message) {
        long retryAfter = tryConsume(bucket, key, max, window);
        if (retryAfter > 0) {
            throw new RateLimitExceededException(code, message, retryAfter);
        }
    }

    /** Records one hit and returns 0, or returns the seconds to wait when the limit is reached. */
    public long tryConsume(String bucket, String key, int max, Duration window) {
        Instant now = Instant.now(clock);
        Deque<Instant> deque = hits.computeIfAbsent(bucket + '|' + key, k -> new ArrayDeque<>());
        synchronized (deque) {
            prune(deque, now, window);
            if (deque.size() >= max) {
                return secondsUntil(deque.peekFirst().plus(window), now);
            }
            deque.addLast(now);
        }
        cleanupIfLarge(window);
        return 0;
    }

    /** Throws when {@code max} hits already happened, without recording a new one. */
    public void check(String bucket, String key, int max, Duration window, String code, String message) {
        Instant now = Instant.now(clock);
        Deque<Instant> deque = hits.get(bucket + '|' + key);
        if (deque == null) {
            return;
        }
        synchronized (deque) {
            prune(deque, now, window);
            if (deque.size() >= max) {
                throw new RateLimitExceededException(code, message,
                        secondsUntil(deque.peekFirst().plus(window), now));
            }
        }
    }

    /** Records a hit without checking (for example a failed login). */
    public void record(String bucket, String key) {
        Deque<Instant> deque = hits.computeIfAbsent(bucket + '|' + key, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast(Instant.now(clock));
        }
    }

    /** Forgets every hit of the key (for example after a successful login). */
    public void reset(String bucket, String key) {
        hits.remove(bucket + '|' + key);
    }

    private static void prune(Deque<Instant> deque, Instant now, Duration window) {
        Instant cutoff = now.minus(window);
        while (!deque.isEmpty() && !deque.peekFirst().isAfter(cutoff)) {
            deque.removeFirst();
        }
    }

    private static long secondsUntil(Instant instant, Instant now) {
        return Math.max(1, Duration.between(now, instant).toSeconds() + 1);
    }

    private void cleanupIfLarge(Duration window) {
        if (hits.size() < CLEANUP_THRESHOLD) {
            return;
        }
        Instant cutoff = Instant.now(clock).minus(window.multipliedBy(4));
        hits.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                Instant last = e.getValue().peekLast();
                return last == null || last.isBefore(cutoff);
            }
        });
    }
}
