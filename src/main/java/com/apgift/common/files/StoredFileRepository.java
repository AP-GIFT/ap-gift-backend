package com.apgift.common.files;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Internal; modules use {@link FileStorageService}. */
public interface StoredFileRepository extends JpaRepository<StoredFile, Long> {

    Optional<StoredFile> findByPublicIdAndDeletedAtIsNull(UUID publicId);
}
