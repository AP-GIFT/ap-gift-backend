package com.apgift.accounts.backup;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * "app.backup": database backup and restore with the PostgreSQL client tools.
 *
 * @param directory           folder for backup files (BACKUP_DIR, default ./var/backups, git-ignored)
 * @param pgDumpPath          pg_dump executable (BACKUP_PG_DUMP_PATH); its major version must be >= the server's
 * @param pgRestorePath       pg_restore executable (BACKUP_PG_RESTORE_PATH)
 * @param timeout             maximum run time of one pg_dump or pg_restore
 * @param restoreEnabled      restore is off unless BACKUP_RESTORE_ENABLED=true
 * @param restoreAllowedHosts database hosts a restore may write to (BACKUP_RESTORE_ALLOWED_HOSTS,
 *                            default localhost only), so the shared cloud database is never overwritten by mistake
 */
@ConfigurationProperties(prefix = "app.backup")
public record BackupProperties(String directory, String pgDumpPath, String pgRestorePath, Duration timeout,
        Boolean restoreEnabled, List<String> restoreAllowedHosts) {

    public BackupProperties {
        directory = directory == null || directory.isBlank() ? "./var/backups" : directory;
        pgDumpPath = pgDumpPath == null || pgDumpPath.isBlank() ? "pg_dump" : pgDumpPath;
        pgRestorePath = pgRestorePath == null || pgRestorePath.isBlank() ? "pg_restore" : pgRestorePath;
        timeout = timeout == null ? Duration.ofMinutes(10) : timeout;
        restoreEnabled = restoreEnabled != null && restoreEnabled;
        restoreAllowedHosts = restoreAllowedHosts == null || restoreAllowedHosts.isEmpty()
                ? List.of("localhost", "127.0.0.1")
                : restoreAllowedHosts.stream().map(String::trim).filter(h -> !h.isEmpty()).toList();
    }
}
