package com.apgift.accounts.messaging;

import com.apgift.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/** 503: the message could not be handed to a delivery provider. */
public class MessageDeliveryException extends ApiException {

    public MessageDeliveryException(String code, String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }
}
