package com.apgift.common.exception;

import org.springframework.http.HttpStatus;

/** 422: the request is well formed but breaks a business rule (for example a blocked delivery date). */
public class BusinessRuleException extends ApiException {

    public BusinessRuleException(String code, String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, code, message);
    }
}
