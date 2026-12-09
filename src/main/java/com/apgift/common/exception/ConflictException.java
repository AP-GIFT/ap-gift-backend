package com.apgift.common.exception;

import org.springframework.http.HttpStatus;

/** 409: the request conflicts with the current state (duplicate, stale version, invalid transition). */
public class ConflictException extends ApiException {

    public ConflictException(String code, String message) {
        super(HttpStatus.CONFLICT, code, message);
    }
}
