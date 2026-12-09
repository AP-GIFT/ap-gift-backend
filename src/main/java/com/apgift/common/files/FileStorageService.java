package com.apgift.common.files;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.Actor;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.web.ApiPaths;
import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Shared secure upload and download utility for every module.
 *
 * <ul>
 *   <li>The real type is detected from the file's bytes; the name and Content-Type header are not trusted.</li>
 *   <li>Files are stored under a random key; the original name is kept only as metadata.</li>
 *   <li>Reads check visibility: PUBLIC for anyone, PRIVATE only for the uploader or the OWNER.</li>
 * </ul>
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);
    private static final int HEAD_BYTES = 16;

    private final StoredFileRepository files;
    private final FileStorage storage;
    private final AuditLogService auditLog;
    private final Clock clock;

    public FileStorageService(StoredFileRepository files, FileStorage storage, AuditLogService auditLog,
            Clock clock) {
        this.files = files;
        this.storage = storage;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /** URL path under which a stored file is served, for example /api/v1/files/{uuid}. */
    public static String urlOf(UUID publicId) {
        return ApiPaths.V1 + "/files/" + publicId;
    }

    /** Validates and stores an upload for the given user. */
    @Transactional
    public StoredFile store(MultipartFile upload, UploadPolicy policy, Long uploadedBy) {
        if (upload == null || upload.isEmpty()) {
            throw new BusinessRuleException("FILE_REQUIRED", "Choose a file to upload.");
        }
        if (upload.getSize() > policy.maxBytes()) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
                    "The file is too large. Maximum size is " + (policy.maxBytes() / 1024 / 1024) + " MB.");
        }
        byte[] head;
        try (InputStream in = upload.getInputStream()) {
            head = in.readNBytes(HEAD_BYTES);
        } catch (IOException ex) {
            throw new BusinessRuleException("FILE_UNREADABLE", "The file could not be read.");
        }
        String detected = FileTypeDetector.detect(head);
        if (detected == null || !policy.allowedTypes().contains(detected)) {
            throw new BusinessRuleException("FILE_TYPE_NOT_ALLOWED",
                    "This file type is not allowed. Allowed: " + describe(policy) + ".");
        }

        UUID publicId = UUID.randomUUID();
        Instant now = Instant.now(clock);
        LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
        String storageKey = "%s/%d/%02d/%s%s".formatted(policy.purpose().toLowerCase(), day.getYear(),
                day.getMonthValue(), publicId, FileTypeDetector.extension(detected));
        String sha256;
        try (InputStream in = upload.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream digestIn = new DigestInputStream(in, digest)) {
                storage.write(storageKey, digestIn);
            }
            sha256 = HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException ex) {
            log.error("Could not store upload for purpose {}", policy.purpose(), ex);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_STORAGE_FAILED",
                    "The file could not be saved. Please try again.");
        }

        StoredFile saved = files.save(new StoredFile(publicId, uploadedBy, policy.purpose(), policy.visibility(),
                safeName(upload.getOriginalFilename(), detected), detected, upload.getSize(), sha256, storageKey,
                now));
        auditLog.record("FILE_UPLOADED", "stored_file", publicId,
                Map.of("purpose", policy.purpose(), "sizeBytes", upload.getSize()));
        return saved;
    }

    /** Opens a file for the current caller, enforcing visibility. Unknown or forbidden files are 404. */
    @Transactional(readOnly = true)
    public FileContent open(UUID publicId) {
        StoredFile file = files.findByPublicIdAndDeletedAtIsNull(publicId).orElseThrow(FileStorageService::notFound);
        if (file.getVisibility() == FileVisibility.PRIVATE) {
            Actor actor = AuditLogService.currentActor();
            boolean owner = "OWNER".equals(actor.role());
            boolean uploader = actor.userId() != null && actor.userId().equals(file.getUploadedBy());
            if (!owner && !uploader) {
                throw notFound(); // do not reveal that the file exists
            }
        }
        try {
            return new FileContent(file, storage.read(file.getStorageKey()));
        } catch (IOException ex) {
            log.warn("Stored file {} is missing from storage", publicId);
            throw notFound();
        }
    }

    /**
     * Opens a PRIVATE file whose access the calling module has already checked against its own records (for
     * example a cart reference image or a design proof that belongs to the caller's cart or order). The file must
     * have the expected purpose; unknown, deleted or mismatched files are 404.
     */
    @Transactional(readOnly = true)
    public FileContent openAuthorized(Long fileId, String expectedPurpose) {
        StoredFile file = findActive(fileId).filter(f -> f.getPurpose().equals(expectedPurpose))
                .orElseThrow(FileStorageService::notFound);
        try {
            return new FileContent(file, storage.read(file.getStorageKey()));
        } catch (IOException ex) {
            log.warn("Stored file {} is missing from storage", file.getPublicId());
            throw notFound();
        }
    }

    /** A stored, not deleted file by its public id. */
    @Transactional(readOnly = true)
    public java.util.Optional<StoredFile> findActiveByPublicId(UUID publicId) {
        return publicId == null ? java.util.Optional.empty() : files.findByPublicIdAndDeletedAtIsNull(publicId);
    }

    /** A stored, not deleted file by its internal id (for modules that keep the id as a foreign key). */
    @Transactional(readOnly = true)
    public java.util.Optional<StoredFile> findActive(Long id) {
        return id == null ? java.util.Optional.empty() : files.findById(id).filter(f -> !f.isDeleted());
    }

    /** Marks a file deleted and removes its bytes (used when a logo is replaced). */
    @Transactional
    public void delete(StoredFile file) {
        file.markDeleted(Instant.now(clock));
        files.save(file);
        try {
            storage.delete(file.getStorageKey());
        } catch (IOException ex) {
            log.warn("Could not delete stored bytes of {}", file.getPublicId());
        }
    }

    private static String describe(UploadPolicy policy) {
        return String.join(", ", policy.allowedTypes().stream()
                .map(t -> FileTypeDetector.extension(t).substring(1).toUpperCase()).sorted().toList());
    }

    private static String safeName(String original, String type) {
        String name = original == null ? "" : original.replaceAll("[\\\\/\\r\\n\\t\"]", "_").trim();
        if (name.isEmpty()) {
            name = "file" + FileTypeDetector.extension(type);
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "File not found.");
    }

    /** An opened file: close the stream after use. */
    public record FileContent(StoredFile file, InputStream stream) {
    }
}
