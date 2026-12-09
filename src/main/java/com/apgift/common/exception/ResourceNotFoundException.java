package com.apgift.common.exception;

import org.springframework.http.HttpStatus;

/** 404: the requested record does not exist or the caller may not know it exists. */
public class ResourceNotFoundException extends ApiException {

    public ResourceNotFoundException(String resource, Object id) {
        super(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", resource + " not found: " + id);
    }
}
