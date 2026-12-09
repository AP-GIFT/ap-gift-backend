package com.apgift.common.files;

import java.time.Instant;
import java.util.UUID;

/** Public description of a stored file; {@code url} is relative to the API origin. */
public record StoredFileResponse(UUID id, String purpose, FileVisibility visibility, String originalName,
        String contentType, long sizeBytes, Instant createdAt, String url) {

    public static StoredFileResponse from(StoredFile file) {
        return new StoredFileResponse(file.getPublicId(), file.getPurpose(), file.getVisibility(),
                file.getOriginalName(), file.getContentType(), file.getSizeBytes(), file.getCreatedAt(),
                FileStorageService.urlOf(file.getPublicId()));
    }
}
