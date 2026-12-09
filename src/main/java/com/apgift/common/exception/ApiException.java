package com.apgift.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Base class for expected business errors. Modules throw a subclass (or this class
 * with a module-specific code such as "STOCK_UNAVAILABLE") and the global handler
 * turns it into the standard error response.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
