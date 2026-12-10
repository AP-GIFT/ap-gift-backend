package com.apgift.common.files;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * At start-up, copies files that are recorded in stored_files but whose bytes are only in this computer's local
 * upload folder into the database, so the other backends sharing the database can serve them too. Files uploaded
 * on another computer (not in this folder) are left for that computer to copy. Safe to run on every start.
 */
@Component
@ConditionalOnProperty(name = "app.storage.type", havingValue = "database", matchIfMissing = true)
public class LocalFilesImporter {

    private static final Logger log = LoggerFactory.getLogger(LocalFilesImporter.class);

    private final JdbcTemplate jdbc;
    private final LocalFileStorage local;
    private final DatabaseFileStorage database;

    public LocalFilesImporter(JdbcTemplate jdbc, LocalFileStorage local, DatabaseFileStorage database) {
        this.jdbc = jdbc;
        this.local = local;
        this.database = database;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    public void onStartup() {
        try {
            Result r = importMissing();
            if (r.copied() > 0 || r.notHere() > 0) {
                log.info("Uploaded files: copied {} from the local upload folder into the database; {} are not in "
                        + "the database or on this computer (uploaded elsewhere before shared storage).",
                        r.copied(), r.notHere());
            }
        } catch (RuntimeException ex) {
            log.error("Could not copy local uploaded files into the database: {}", ex.getMessage(), ex);
        }
    }

    /** What an import did. */
    public record Result(int copied, int notHere) {
    }

    /** Copies every missing file that exists locally. */
    public Result importMissing() {
        List<String> missing = jdbc.queryForList("""
                select f.storage_key from stored_files f
                where f.deleted_at is null
                  and not exists (select 1 from stored_file_contents c where c.storage_key = f.storage_key)
                order by f.id
                """, String.class);
        int copied = 0;
        int notHere = 0;
        for (String key : missing) {
            if (!local.exists(key)) {
                notHere++;
                continue;
            }
            try (InputStream in = local.read(key)) {
                database.save(key, in.readAllBytes());
                copied++;
            } catch (IOException ex) {
                log.warn("Could not read local file {}: {}", key, ex.getMessage());
                notHere++;
            }
        }
        return new Result(copied, notHere);
    }
}
