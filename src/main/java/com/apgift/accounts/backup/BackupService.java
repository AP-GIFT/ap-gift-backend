package com.apgift.accounts.backup;

import com.apgift.accounts.password.PasswordResetTokenRepository;
import com.apgift.accounts.session.AuthSessionService;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.AuditEntry;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Owner-only database backups (pg_dump custom format) and a guarded restore (pg_restore).
 *
 * <p>Restore safety controls: disabled unless BACKUP_RESTORE_ENABLED=true; only to hosts in
 * BACKUP_RESTORE_ALLOWED_HOSTS (default localhost); the owner re-enters their password and
 * types "RESTORE {reference}"; the file checksum and schema version must match; a fresh
 * PRE_RESTORE backup is taken first; afterwards every session is signed out. Backup and
 * audit tables are excluded from backup files so a restore never rewrites them.
 *
 * <p>Uploaded files (logo, receipts, designs) live outside the database and are not part of
 * these backups.
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    private static final DateTimeFormatter REF_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final BackupRecordRepository records;
    private final BackupProperties properties;
    private final PostgresTools tools;
    private final AuthSessionService sessions;
    private final PasswordResetTokenRepository resetTokens;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLog;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final DatabaseTarget target;
    private final Path directory;
    private final ReentrantLock operationLock = new ReentrantLock();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "backup-worker");
        t.setDaemon(true);
        return t;
    });

    public BackupService(BackupRecordRepository records, BackupProperties properties, PostgresTools tools,
            AuthSessionService sessions, PasswordResetTokenRepository resetTokens, UserRepository users,
            PasswordEncoder passwordEncoder, AuditLogService auditLog, JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager, Clock clock,
            @Value("${spring.flyway.url:${spring.datasource.url}}") String databaseUrl,
            @Value("${spring.datasource.username:}") String username,
            @Value("${spring.datasource.password:}") String password) {
        this.records = records;
        this.properties = properties;
        this.tools = tools;
        this.sessions = sessions;
        this.resetTokens = resetTokens;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.auditLog = auditLog;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.target = DatabaseTarget.fromJdbc(databaseUrl, username, password);
        this.directory = Path.of(properties.directory()).toAbsolutePath().normalize();
    }

    /** Backups that were running when the application stopped can never finish. */
    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedBackups() {
        tx.executeWithoutResult(s -> records.findTop50ByOrderByStartedAtDescIdDesc().stream()
                .filter(r -> r.getStatus() == BackupRecord.Status.RUNNING)
                .forEach(r -> r.fail("Interrupted by an application restart", Instant.now(clock))));
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public BackupStatusResponse status() {
        BackupRecord last = records.findFirstByStatusOrderByCompletedAtDesc(BackupRecord.Status.CREATED).orElse(null);
        String version = tools.dumpVersion();
        return new BackupStatusResponse(version != null, version, properties.restoreEnabled(),
                properties.restoreEnabled() && restoreHostAllowed(), target.host(),
                records.existsByStatus(BackupRecord.Status.RUNNING) || operationLock.isLocked(),
                last == null ? null : BackupResponse.from(last));
    }

    public List<BackupResponse> list() {
        return records.findTop50ByOrderByStartedAtDescIdDesc().stream().map(BackupResponse::from).toList();
    }

    /** Starts a backup in the background; poll the list for its status. */
    public BackupResponse start(long ownerId) {
        requireTool();
        if (!operationLock.tryLock()) {
            throw busy();
        }
        try {
            if (records.existsByStatus(BackupRecord.Status.RUNNING)) {
                throw busy();
            }
            BackupRecord record = tx.execute(s -> records.save(
                    new BackupRecord(newReference(), BackupRecord.Trigger.MANUAL, Instant.now(clock), ownerId)));
            auditLog.record("BACKUP_STARTED", "backup", record.getReference(), null);
            executor.submit(() -> {
                operationLock.lock();
                try {
                    runDump(record.getId());
                } finally {
                    operationLock.unlock();
                }
            });
            return BackupResponse.from(record);
        } finally {
            operationLock.unlock();
        }
    }

    public DownloadableBackup download(String reference) {
        BackupRecord record = createdBackup(reference);
        Path file = fileOf(record);
        if (!Files.isRegularFile(file)) {
            throw new ApiException(HttpStatus.GONE, "BACKUP_FILE_MISSING",
                    "The backup file is no longer on the server.");
        }
        auditLog.record("BACKUP_DOWNLOADED", "backup", reference, null);
        return new DownloadableBackup(record.getFileName(), new FileSystemResource(file), record.getSizeBytes());
    }

    /**
     * Replaces the current database content with a backup. Runs outside any transaction so
     * the restore never waits on locks held by this request.
     */
    public RestoreResponse restore(String reference, String confirmation, String currentPassword, long ownerId) {
        if (!properties.restoreEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "RESTORE_DISABLED",
                    "Restore is disabled on this server (BACKUP_RESTORE_ENABLED is not true).");
        }
        if (!restoreHostAllowed()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "RESTORE_TARGET_NOT_ALLOWED",
                    "Restore is not allowed for this database host. Add it to BACKUP_RESTORE_ALLOWED_HOSTS only "
                            + "if it is a disposable or approved database.");
        }
        if (!("RESTORE " + reference).equals(confirmation == null ? null : confirmation.trim())) {
            throw new BusinessRuleException("RESTORE_CONFIRMATION_MISMATCH",
                    "Type RESTORE " + reference + " exactly to confirm.");
        }
        User owner = users.findById(ownerId).orElseThrow();
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, owner.getPasswordHash())) {
            throw new BusinessRuleException("CURRENT_PASSWORD_INCORRECT", "Your current password is incorrect.");
        }
        requireTool();
        BackupRecord backup = createdBackup(reference);
        Path file = fileOf(backup);
        if (!Files.isRegularFile(file)) {
            throw new ApiException(HttpStatus.GONE, "BACKUP_FILE_MISSING", "The backup file is no longer on the server.");
        }
        String currentSchema = schemaVersion();
        if (backup.getSchemaVersion() == null || !backup.getSchemaVersion().equals(currentSchema)) {
            throw new BusinessRuleException("BACKUP_SCHEMA_MISMATCH",
                    "This backup was made with database version " + backup.getSchemaVersion()
                            + " but the application now uses " + currentSchema + ". It cannot be restored safely.");
        }
        if (!operationLock.tryLock()) {
            throw busy();
        }
        try {
            if (!backup.getSha256().equals(sha256(file))) {
                throw new BusinessRuleException("BACKUP_CHECKSUM_MISMATCH",
                        "The backup file was changed or damaged. It cannot be restored.");
            }
            BackupRecord safety = tx.execute(s -> records.save(new BackupRecord(newReference(),
                    BackupRecord.Trigger.PRE_RESTORE, Instant.now(clock), ownerId)));
            BackupRecord safetyResult = runDump(safety.getId());
            if (safetyResult.getStatus() != BackupRecord.Status.CREATED) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PRE_RESTORE_BACKUP_FAILED",
                        "A safety backup of the current data could not be made, so nothing was restored.");
            }
            log.warn("Restoring database {} from backup {}", target, reference);
            PostgresTools.Result result = tools.restore(target, file);
            Instant now = Instant.now(clock);
            if (result.exitCode() != 0) {
                auditLog.recordIndependently(new AuditEntry("BACKUP_RESTORE_FAILED", ownerId, "OWNER", "backup",
                        reference, null, Map.of("safetyBackup", safety.getReference())));
                log.error("Restore of {} failed: {}", reference, result.safeSummary());
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "RESTORE_FAILED",
                        "The restore failed and was rolled back. The current data was not changed.");
            }
            int signedOut = tx.execute(s -> {
                resetTokens.invalidateAll(now);
                records.findByReference(reference).ifPresent(r -> r.markRestored(now));
                return sessions.revokeEverySession(AuthSessionService.REASON_DATABASE_RESTORED);
            });
            auditLog.recordIndependently(new AuditEntry("BACKUP_RESTORED", ownerId, "OWNER", "backup", reference,
                    null, Map.of("safetyBackup", safety.getReference(), "sessionsSignedOut", signedOut)));
            return new RestoreResponse(reference, safety.getReference(), now, true);
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BACKUP_TOOL_UNAVAILABLE",
                    "pg_restore could not be started. Check BACKUP_PG_RESTORE_PATH.");
        } finally {
            operationLock.unlock();
        }
    }

    /** Runs pg_dump for an existing RUNNING record and stores the outcome. */
    BackupRecord runDump(long recordId) {
        BackupRecord record = records.findById(recordId).orElseThrow();
        Path finalFile = fileOf(record);
        Path partFile = finalFile.resolveSibling(record.getFileName() + ".part");
        String failure = null;
        long size = 0;
        String hash = null;
        String schema = null;
        try {
            Files.createDirectories(directory);
            schema = schemaVersion();
            PostgresTools.Result result = tools.dump(target, partFile);
            if (result.exitCode() != 0) {
                failure = "pg_dump failed: " + result.safeSummary();
            } else {
                Files.move(partFile, finalFile, StandardCopyOption.REPLACE_EXISTING);
                size = Files.size(finalFile);
                hash = sha256(finalFile);
            }
        } catch (IOException | RuntimeException ex) {
            failure = "Backup could not be written: " + ex.getClass().getSimpleName();
            log.error("Backup {} failed", record.getReference(), ex);
        }
        final String finalFailure = failure;
        final long finalSize = size;
        final String finalHash = hash;
        final String finalSchema = schema;
        BackupRecord saved = tx.execute(s -> {
            BackupRecord r = records.findById(recordId).orElseThrow();
            if (finalFailure == null) {
                r.succeed(finalSize, finalHash, finalSchema, Instant.now(clock));
            } else {
                r.fail(finalFailure, Instant.now(clock));
            }
            return records.save(r);
        });
        try {
            Files.deleteIfExists(partFile);
        } catch (IOException ignored) {
            // leftover partial file is harmless
        }
        auditLog.recordIndependently(new AuditEntry(failure == null ? "BACKUP_CREATED" : "BACKUP_FAILED",
                record.getCreatedBy(), "OWNER", "backup", record.getReference(), null,
                Map.of("trigger", record.getTriggerType().name())));
        return saved;
    }

    private String schemaVersion() {
        List<String> versions = jdbc.queryForList("""
                select version from flyway_schema_history
                where success and version is not null order by installed_rank desc limit 1
                """, String.class);
        return versions.isEmpty() ? "none" : versions.getFirst();
    }

    private boolean restoreHostAllowed() {
        return properties.restoreAllowedHosts().stream().anyMatch(h -> h.equalsIgnoreCase(target.host()));
    }

    private void requireTool() {
        if (tools.dumpVersion() == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BACKUP_TOOL_UNAVAILABLE",
                    "pg_dump is not available on the server. Install the PostgreSQL client tools and set "
                            + "BACKUP_PG_DUMP_PATH and BACKUP_PG_RESTORE_PATH.");
        }
    }

    private BackupRecord createdBackup(String reference) {
        BackupRecord record = records.findByReference(reference)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BACKUP_NOT_FOUND", "Backup not found."));
        if (record.getStatus() != BackupRecord.Status.CREATED) {
            throw new ConflictException("BACKUP_NOT_AVAILABLE", "This backup did not complete successfully.");
        }
        return record;
    }

    private Path fileOf(BackupRecord record) {
        Path file = directory.resolve(record.getFileName()).normalize();
        if (!file.startsWith(directory)) {
            throw new IllegalStateException("Invalid backup file name");
        }
        return file;
    }

    private String newReference() {
        String ref = "BKP-" + REF_FORMAT.format(Instant.now(clock).atZone(ZoneId.of("Asia/Colombo")));
        int suffix = 1;
        String candidate = ref;
        while (records.findByReference(candidate).isPresent()) {
            candidate = ref + "-" + (++suffix);
        }
        return candidate;
    }

    private static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static ApiException busy() {
        return new ConflictException("BACKUP_IN_PROGRESS", "Another backup or restore is running. Try again shortly.");
    }

    public record BackupResponse(String reference, BackupRecord.Status status, BackupRecord.Trigger trigger,
            Long sizeBytes, String sha256, String schemaVersion, Instant startedAt, Instant completedAt,
            String failureReason, Instant lastRestoredAt) {

        static BackupResponse from(BackupRecord r) {
            return new BackupResponse(r.getReference(), r.getStatus(), r.getTriggerType(), r.getSizeBytes(),
                    r.getSha256(), r.getSchemaVersion(), r.getStartedAt(), r.getCompletedAt(), r.getFailureReason(),
                    r.getLastRestoredAt());
        }
    }

    /**
     * @param toolAvailable  pg_dump can be run on the server
     * @param restoreAllowed restore is enabled and the database host is on the allow-list
     */
    public record BackupStatusResponse(boolean toolAvailable, String toolVersion, boolean restoreEnabled,
            boolean restoreAllowed, String databaseHost, boolean running, BackupResponse lastSuccessful) {
    }

    public record RestoreResponse(String restoredReference, String safetyBackupReference, Instant restoredAt,
            boolean signInRequired) {
    }

    public record DownloadableBackup(String fileName, Resource resource, Long sizeBytes) {
    }
}
