package com.apgift.common.ratelimit;

import com.apgift.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/** 429 Too Many Requests. The global handler adds a Retry-After header. */
public class RateLimitExceededException extends ApiException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(String code, String message, long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, code, message);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
