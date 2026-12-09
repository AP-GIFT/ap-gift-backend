package com.apgift.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.apgift.common.ratelimit.RateLimitExceededException;
import com.apgift.common.ratelimit.RateLimiter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-09T10:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void blocksAfterTheLimitAndReleasesAfterTheWindow() {
        MutableClock clock = new MutableClock();
        RateLimiter limiter = new RateLimiter(clock);
        for (int i = 0; i < 3; i++) {
            limiter.consume("login-ip", "203.0.113.5", 3, Duration.ofMinutes(15), "LIMIT", "limited");
        }
        assertThatThrownBy(() -> limiter.consume("login-ip", "203.0.113.5", 3, Duration.ofMinutes(15), "LIMIT",
                "limited"))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> assertThat(((RateLimitExceededException) ex).getRetryAfterSeconds())
                        .isBetween(1L, 901L));
        // Other keys are independent.
        limiter.consume("login-ip", "203.0.113.6", 3, Duration.ofMinutes(15), "LIMIT", "limited");

        clock.now = clock.now.plus(Duration.ofMinutes(16));
        limiter.consume("login-ip", "203.0.113.5", 3, Duration.ofMinutes(15), "LIMIT", "limited");
    }

    @Test
    void failureCountingCanBeReset() {
        RateLimiter limiter = new RateLimiter(new MutableClock());
        limiter.record("fail", "user:1");
        limiter.record("fail", "user:1");
        assertThatThrownBy(() -> limiter.check("fail", "user:1", 2, Duration.ofMinutes(15), "LOCKED", "locked"))
                .isInstanceOf(RateLimitExceededException.class);
        limiter.reset("fail", "user:1");
        limiter.check("fail", "user:1", 2, Duration.ofMinutes(15), "LOCKED", "locked");
    }
}
