package com.apgift.common.files;

import static org.assertj.core.api.Assertions.assertThat;

import com.apgift.catalog.CatalogUploads;
import java.io.InputStream;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** Uploaded bytes live in the shared database, and older local-only files are copied in at start-up. */
@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class DatabaseFileStorageIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DB_URL");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
        registry.add("app.security.jwt.secret", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
        registry.add("app.security.owner.email", () -> "");
        registry.add("app.security.owner.password", () -> "");
        registry.add("app.storage.directory",
                () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads-" + UUID.randomUUID());
    }

    @Autowired
    private FileStorageService files;
    @Autowired
    private FileStorage storage;
    @Autowired
    private LocalFileStorage local;
    @Autowired
    private LocalFilesImporter importer;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void uploadsAreStoredInTheDatabaseAndOldLocalFilesAreCopiedIn() throws Exception {
        assertThat(storage).isInstanceOf(DatabaseFileStorage.class);
        byte[] webp = new ClassPathResource("demo/images/apgift-demo-01-brown-teddy-1.webp").getContentAsByteArray();
        StoredFile stored = files.store(new MockMultipartFile("file", "teddy.webp", "image/webp", webp),
                CatalogUploads.PRODUCT_IMAGE, null);

        assertThat(contentRows(stored)).isEqualTo(1);
        assertThat(local.exists(stored.getStorageKey())).isFalse(); // nothing on this computer's disk
        try (InputStream in = files.open(stored.getPublicId()).stream()) {
            assertThat(in.readAllBytes()).isEqualTo(webp);
        }

        // A file uploaded before shared storage: bytes only in the local folder.
        jdbc.update("delete from stored_file_contents where storage_key = ?", stored.getStorageKey());
        local.write(stored.getStorageKey(), new ClassPathResource(
                "demo/images/apgift-demo-01-brown-teddy-1.webp").getInputStream());
        try (InputStream in = files.open(stored.getPublicId()).stream()) {
            assertThat(in.readAllBytes()).isEqualTo(webp); // local fallback
        }
        assertThat(importer.importMissing().copied()).isGreaterThanOrEqualTo(1);
        assertThat(contentRows(stored)).isEqualTo(1);
        local.delete(stored.getStorageKey());
        try (InputStream in = files.open(stored.getPublicId()).stream()) {
            assertThat(in.readAllBytes()).isEqualTo(webp); // now served from the database for everyone
        }

        files.delete(stored);
        assertThat(contentRows(stored)).isZero();
    }

    private int contentRows(StoredFile f) {
        return jdbc.queryForObject("select count(*) from stored_file_contents where storage_key = ?", Integer.class,
                f.getStorageKey());
    }
}
