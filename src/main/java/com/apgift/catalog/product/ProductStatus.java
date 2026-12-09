package com.apgift.catalog.product;

/** Only ACTIVE products are public. ARCHIVED replaces deletion so historical orders keep their references. */
public enum ProductStatus {
    ACTIVE,
    INACTIVE,
    ARCHIVED
}
