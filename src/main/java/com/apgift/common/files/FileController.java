package com.apgift.common.files;

import com.apgift.common.files.FileStorageService.FileContent;
import com.apgift.common.web.ApiPaths;
import java.time.Duration;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authorized file download. PUBLIC files are readable without signing in; PRIVATE files
 * need the uploader's or the owner's access token. Unknown ids and forbidden files are 404.
 */
@RestController
public class FileController {

    private final FileStorageService fileStorage;

    public FileController(FileStorageService fileStorage) {
        this.fileStorage = fileStorage;
    }

    @GetMapping(ApiPaths.V1 + "/files/{publicId}")
    public ResponseEntity<InputStreamResource> download(@PathVariable UUID publicId) {
        FileContent content = fileStorage.open(publicId);
        StoredFile file = content.file();
        boolean image = file.getContentType().startsWith("image/");
        ContentDisposition disposition = (image ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.getOriginalName()).build();
        CacheControl cache = file.getVisibility() == FileVisibility.PUBLIC
                ? CacheControl.maxAge(Duration.ofHours(1)).cachePublic()
                : CacheControl.noStore().cachePrivate();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.getContentType()))
                .contentLength(file.getSizeBytes())
                .cacheControl(cache)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .body(new InputStreamResource(content.stream()));
    }
}
