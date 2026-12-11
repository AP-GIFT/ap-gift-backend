package com.apgift.catalog;

import com.apgift.common.files.FileVisibility;
import com.apgift.common.files.UploadPolicy;
import java.util.Set;

/** Upload rules for catalog images (public files served by GET /api/v1/files/{id}). */
/** Upload rules for catalog images (public files served by GET /api/v1/files/{id}). */
/** Upload rules for catalog images (public files served by GET /api/v1/files/{id}). */
public final class CatalogUploads {

    public static final UploadPolicy PRODUCT_IMAGE = new UploadPolicy("PRODUCT_IMAGE",
            Set.of(UploadPolicy.PNG, UploadPolicy.JPEG, UploadPolicy.WEBP), 5L * 1024 * 1024, FileVisibility.PUBLIC);

    public static final UploadPolicy CATEGORY_IMAGE = new UploadPolicy("CATEGORY_IMAGE",
            Set.of(UploadPolicy.PNG, UploadPolicy.JPEG, UploadPolicy.WEBP), 2L * 1024 * 1024, FileVisibility.PUBLIC);

    public static final int MAX_IMAGES_PER_PRODUCT = 8;

    private CatalogUploads() {
    }
}
