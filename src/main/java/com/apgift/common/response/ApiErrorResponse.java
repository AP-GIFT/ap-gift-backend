package com.apgift.common.response;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * Standard error body returned by every endpoint.
 *
 * <pre>
 * {
 *   "timestamp": "2026-12-09T08:30:00Z",
 *   "status": 400,
 *   "error": "Bad Request",
 *   "code": "VALIDATION_FAILED",
 *   "message": "Some fields are invalid.",
 *   "path": "/api/v1/...",
 *   "fieldErrors": [ { "field": "phone", "message": "must not be blank" } ]
 * }
 * </pre>
 *
 * {@code code} is a stable machine-readable value the frontend can switch on;
 * {@code message} is safe to show to users and never contains stack traces.
 */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        List<FieldErrorResponse> fieldErrors) {

    public static ApiErrorResponse of(Clock clock, HttpStatus status, String code, String message, String path) {
        return of(clock, status, code, message, path, List.of());
    }

    public static ApiErrorResponse of(Clock clock, HttpStatus status, String code, String message, String path,
            List<FieldErrorResponse> fieldErrors) {
        return new ApiErrorResponse(Instant.now(clock), status.value(), status.getReasonPhrase(), code, message,
                path, fieldErrors);
    }

    public record FieldErrorResponse(String field, String message) {
    }
}
