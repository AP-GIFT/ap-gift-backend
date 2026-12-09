package com.apgift.finance.api;

import com.apgift.common.files.FileVisibility;
import com.apgift.common.files.UploadPolicy;
import java.util.Set;

/** Upload policies owned by Module 7. */
public final class FinanceUploads {

    private FinanceUploads() {
    }

    /** Bank transfer receipt: JPG, PNG, WebP or PDF up to 5 MB, PRIVATE (uploader and owner only). */
    public static final UploadPolicy PAYMENT_RECEIPT = new UploadPolicy("PAYMENT_RECEIPT",
            Set.of(UploadPolicy.JPEG, UploadPolicy.PNG, UploadPolicy.WEBP, UploadPolicy.PDF), 5L * 1024 * 1024,
            FileVisibility.PRIVATE);
}
