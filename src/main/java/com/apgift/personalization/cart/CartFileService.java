package com.apgift.personalization.cart;

import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.FileStorageService.FileContent;
import com.apgift.common.files.FileVisibility;
import com.apgift.common.files.StoredFile;
import com.apgift.common.files.UploadPolicy;
import com.apgift.common.web.ApiPaths;
import com.apgift.personalization.cart.CartDtos.FileRef;
import com.apgift.personalization.config.PersonalizationProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Reference images for personalization, special requests and bulk inquiries, stored with the shared Module 1
 * upload utility as PRIVATE files and linked to the uploading cart. Only that cart (or the owner through
 * {@code /api/v1/files}) can read them.
 */
@Service
public class CartFileService {

    /** JPG, PNG or WebP up to 5 MB (the API's multipart limit), private. */
    public static final UploadPolicy REFERENCE_IMAGE = new UploadPolicy("CART_REFERENCE_IMAGE",
            Set.of(UploadPolicy.JPEG, UploadPolicy.PNG, UploadPolicy.WEBP), 5L * 1024 * 1024, FileVisibility.PRIVATE);

    private final FileStorageService fileStorage;
    private final CartFileRepository cartFiles;
    private final PersonalizationProperties properties;
    private final Clock clock;

    public CartFileService(FileStorageService fileStorage, CartFileRepository cartFiles,
            PersonalizationProperties properties, Clock clock) {
        this.fileStorage = fileStorage;
        this.cartFiles = cartFiles;
        this.properties = properties;
        this.clock = clock;
    }

    FileRef upload(Cart cart, MultipartFile upload, Long customerId) {
        if (cartFiles.countByCartId(cart.getId()) >= properties.maxCartFiles()) {
            throw new BusinessRuleException("CART_FILE_LIMIT", "This cart already has the maximum number of images.");
        }
        StoredFile stored = fileStorage.store(upload, REFERENCE_IMAGE, customerId);
        cartFiles.save(new CartFile(cart.getId(), stored.getId(), Instant.now(clock)));
        return ref(stored);
    }

    /** The internal id of a cart upload, or 422 when the id is not an image of this cart. Null stays null. */
    public Long requireOwnedFile(Cart cart, UUID publicId) {
        if (publicId == null) {
            return null;
        }
        return fileStorage.findActiveByPublicId(publicId)
                .filter(f -> cartFiles.findByCartIdAndStoredFileId(cart.getId(), f.getId()).isPresent())
                .map(StoredFile::getId)
                .orElseThrow(() -> new BusinessRuleException("REFERENCE_IMAGE_NOT_FOUND",
                        "The reference image was not found. Please upload it again."));
    }

    FileContent open(Cart cart, UUID publicId) {
        StoredFile file = fileStorage.findActiveByPublicId(publicId)
                .filter(f -> cart != null && cartFiles.findByCartIdAndStoredFileId(cart.getId(), f.getId()).isPresent())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "File not found."));
        return fileStorage.openAuthorized(file.getId(), REFERENCE_IMAGE.purpose());
    }

    public FileRef ref(Long fileId) {
        return fileId == null ? null : fileStorage.findActive(fileId).map(CartFileService::ref).orElse(null);
    }

    static FileRef ref(StoredFile file) {
        return new FileRef(file.getPublicId(), file.getOriginalName(), file.getContentType(), file.getSizeBytes(),
                ApiPaths.V1 + "/cart/uploads/" + file.getPublicId());
    }
}
