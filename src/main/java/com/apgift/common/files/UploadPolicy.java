package com.apgift.common.files;

import java.util.Set;

/**
 * What a module accepts for one kind of upload. Modules define their own constants, for
 * example a payment-receipt policy in finance.
 *
 * @param purpose      stored with the file, UPPER_SNAKE_CASE, for example "BUSINESS_LOGO"
 * @param allowedTypes accepted content types, checked against the file's actual bytes
 * @param maxBytes     maximum size in bytes (the servlet limit in application.yml still applies)
 * @param visibility   who may read the file later
 */
public record UploadPolicy(String purpose, Set<String> allowedTypes, long maxBytes, FileVisibility visibility) {

    public static final String PNG = "image/png";
    public static final String JPEG = "image/jpeg";
    public static final String WEBP = "image/webp";
    public static final String PDF = "application/pdf";

    /** Public business logo: PNG, JPEG or WebP up to 2 MB. */
    public static final UploadPolicy BUSINESS_LOGO =
            new UploadPolicy("BUSINESS_LOGO", Set.of(PNG, JPEG, WEBP), 2L * 1024 * 1024, FileVisibility.PUBLIC);
}
