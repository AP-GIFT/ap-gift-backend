package com.apgift.accounts.backup;

import com.apgift.accounts.backup.BackupService.BackupResponse;
import com.apgift.accounts.backup.BackupService.BackupStatusResponse;
import com.apgift.accounts.backup.BackupService.DownloadableBackup;
import com.apgift.accounts.backup.BackupService.RestoreResponse;
import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Owner-only backup management (/api/v1/admin/** is OWNER only in SecurityConfig). */
@RestController
public class BackupController {

    private static final String BASE = ApiPaths.ADMIN + "/backups";

    private final BackupService backups;
    private final CurrentUser currentUser;

    public BackupController(BackupService backups, CurrentUser currentUser) {
        this.backups = backups;
        this.currentUser = currentUser;
    }

    @GetMapping(BASE + "/status")
    public BackupStatusResponse status() {
        return backups.status();
    }

    @GetMapping(BASE)
    public List<BackupResponse> list() {
        return backups.list();
    }

    @PostMapping(BASE)
    public ResponseEntity<BackupResponse> create() {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(backups.start(currentUser.id()));
    }

    @GetMapping(BASE + "/{reference}/download")
    public ResponseEntity<Resource> download(@PathVariable String reference) {
        DownloadableBackup file = backups.download(reference);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.resource());
    }

    @PostMapping(BASE + "/{reference}/restore")
    public RestoreResponse restore(@PathVariable String reference, @Valid @RequestBody RestoreRequest request) {
        return backups.restore(reference, request.confirmation(), request.currentPassword(), currentUser.id());
    }

    public record RestoreRequest(@NotBlank @Size(max = 60) String confirmation,
            @NotBlank @Size(max = 200) String currentPassword) {

        @Override
        public String toString() {
            return "RestoreRequest[confirmation=" + confirmation + "]";
        }
    }
}
