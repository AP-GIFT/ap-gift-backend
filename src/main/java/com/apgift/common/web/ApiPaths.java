package com.apgift.common.web;

/** URL prefixes shared by all controllers. */
public final class ApiPaths {

    /** Every endpoint lives under this prefix, for example /api/v1/products. */
    public static final String V1 = "/api/v1";

    /** Owner-only endpoints, for example /api/v1/admin/orders. */
    public static final String ADMIN = V1 + "/admin";

    private ApiPaths() {
    }
}
