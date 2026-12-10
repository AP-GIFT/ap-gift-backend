package com.apgift.common.files;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Default adapter: file bytes are stored in the database (table stored_file_contents), so every backend that shares
 * the database (for example each team member's local backend on the shared Neon database) serves the same images.
 * Writes join the caller's transaction, so a failed upload leaves no bytes behind.
 *
 * <p>Files uploaded before this adapter existed are still on the uploader's disk: they are read from the local
 * folder as a fallback, and {@link LocalFilesImporter} copies them into the database at start-up.</p>
 *
 * <p>Set APP_STORAGE_TYPE=local to keep bytes only in the local folder instead.</p>
 */
@Component
@Primary
@ConditionalOnProperty(name = "app.storage.type", havingValue = "database", matchIfMissing = true)
public class DatabaseFileStorage implements FileStorage {

    private final JdbcTemplate jdbc;
    private final LocalFileStorage local;

    public DatabaseFileStorage(JdbcTemplate jdbc, LocalFileStorage local) {
        this.jdbc = jdbc;
        this.local = local;
    }

    @Override
    public void write(String storageKey, InputStream content) throws IOException {
        save(storageKey, content.readAllBytes());
    }

    @Override
    public InputStream read(String storageKey) throws IOException {
        List<byte[]> rows = jdbc.query("select content from stored_file_contents where storage_key = ?",
                (rs, i) -> rs.getBytes(1), storageKey);
        if (!rows.isEmpty()) {
            return new ByteArrayInputStream(rows.get(0));
        }
        if (local.exists(storageKey)) {
            return local.read(storageKey);
        }
        throw new FileNotFoundException(storageKey);
    }

    @Override
    public void delete(String storageKey) throws IOException {
        jdbc.update("delete from stored_file_contents where storage_key = ?", storageKey);
        local.delete(storageKey);
    }

    /** Inserts or replaces the bytes of one file. */
    void save(String storageKey, byte[] bytes) {
        jdbc.update("""
                insert into stored_file_contents (storage_key, content) values (?, ?)
                on conflict (storage_key) do update set content = excluded.content
                """, storageKey, bytes);
    }
}
