package com.apgift.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Backup and restore against a DISPOSABLE database that this test creates on the local
 * PostgreSQL server (TEST_DB_URL must be localhost and its user needs CREATEDB), and drops
 * afterwards. It never runs against Neon or the shared development database. Needs pg_dump and
 * pg_restore on the PATH (or BACKUP_PG_DUMP_PATH / BACKUP_PG_RESTORE_PATH).
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = IsolatedDatabase.LOCAL_ONLY)
class BackupRestoreIntegrationTest {

    private static final String PASSWORD = "Teddy2026pass";
    private static final String DATABASE = "apgift_restore_test_" + UUID.randomUUID().toString().replace("-", "");
    private static Path backupDir;

    @DynamicPropertySource
    static void disposableDatabase(DynamicPropertyRegistry registry) throws Exception {
        String adminUrl = System.getenv("TEST_DB_URL");
        try (Connection c = DriverManager.getConnection(adminUrl, System.getenv("TEST_DB_USERNAME"),
                System.getenv("TEST_DB_PASSWORD"))) {
            c.createStatement().execute("create database " + DATABASE);
        }
        String url = adminUrl.replaceFirst("(jdbc:postgresql://[^/]+/)[^?]*", "$1" + DATABASE);
        backupDir = Files.createTempDirectory("apgift-backups");
        IsolatedDatabase.register(registry, url);
        registry.add("app.backup.directory", () -> backupDir.toString());
        registry.add("app.backup.restore-enabled", () -> "true");
        registry.add("app.backup.restore-allowed-hosts", () -> "localhost,127.0.0.1");
    }

    @AfterAll
    static void dropDisposableDatabase() throws Exception {
        try (Connection c = DriverManager.getConnection(System.getenv("TEST_DB_URL"),
                System.getenv("TEST_DB_USERNAME"), System.getenv("TEST_DB_PASSWORD"))) {
            c.createStatement().execute("drop database if exists " + DATABASE + " with (force)");
        }
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbc;

    private String ownerToken() throws Exception {
        if (!users.existsByRole(UserRole.OWNER)) {
            users.saveAndFlush(new User("Shop Owner", "owner@test.apgift.local", "+94770000001",
                    passwordEncoder.encode(PASSWORD), UserRole.OWNER));
        }
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"owner@test.apgift.local\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(body, "$.accessToken");
    }

    private String waitForBackup(String token, String reference) throws Exception {
        for (int i = 0; i < 120; i++) {
            String list = mockMvc.perform(get("/api/v1/admin/backups").header("Authorization", token))
                    .andReturn().getResponse().getContentAsString();
            List<String> statuses = JsonPath.read(list, "$[?(@.reference=='" + reference + "')].status");
            if (!statuses.isEmpty() && !"RUNNING".equals(statuses.getFirst())) {
                return statuses.getFirst();
            }
            Thread.sleep(250);
        }
        throw new AssertionError("Backup did not finish");
    }

    @Test
    void ownerCreatesDownloadsAndRestoresABackup() throws Exception {
        String token = ownerToken();
        mockMvc.perform(get("/api/v1/admin/backups/status").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.toolAvailable").value(true))
                .andExpect(jsonPath("$.restoreAllowed").value(true));

        String created = mockMvc.perform(post("/api/v1/admin/backups").header("Authorization", token))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andReturn().getResponse().getContentAsString();
        String reference = JsonPath.read(created, "$.reference");
        assertThat(waitForBackup(token, reference)).isEqualTo("CREATED");

        byte[] file = mockMvc.perform(get("/api/v1/admin/backups/" + reference + "/download")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(reference)))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(file, 0, 5)).isEqualTo("PGDMP"); // pg_dump custom format

        // Data changes after the backup.
        jdbc.update("update business_settings set business_name = 'Changed after backup' where id = 1");

        // Safety controls.
        String restoreUrl = "/api/v1/admin/backups/" + reference + "/restore";
        mockMvc.perform(post(restoreUrl).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmation\":\"RESTORE\",\"currentPassword\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESTORE_CONFIRMATION_MISMATCH"));
        mockMvc.perform(post(restoreUrl).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmation\":\"RESTORE %s\",\"currentPassword\":\"Wrong2026pass\"}"
                                .formatted(reference)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));

        mockMvc.perform(post(restoreUrl).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmation\":\"RESTORE %s\",\"currentPassword\":\"%s\"}"
                                .formatted(reference, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signInRequired").value(true))
                .andExpect(jsonPath("$.safetyBackupReference").isNotEmpty());

        assertThat(jdbc.queryForObject("select business_name from business_settings where id = 1", String.class))
                .isEqualTo("AP Gift and Teddy Bears");
        // Every restored session is signed out, including the owner's current one.
        mockMvc.perform(get("/api/v1/admin/backups").header("Authorization", token))
                .andExpect(status().isUnauthorized());
        // The backup catalogue and audit log survive the restore.
        String fresh = ownerToken();
        mockMvc.perform(get("/api/v1/admin/backups").header("Authorization", fresh))
                .andExpect(jsonPath("$[?(@.trigger=='PRE_RESTORE')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.reference=='" + reference + "')].lastRestoredAt").isNotEmpty());
        assertThat(jdbc.queryForObject("select count(*) from audit_events where action = 'BACKUP_RESTORED'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void customersCannotReachBackups() throws Exception {
        String body = mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Backup Snoop","email":"snoop@test.apgift.local","phone":"0779990001",
                                 "password":"%s"}
                                """.formatted(PASSWORD)))
                .andReturn().getResponse().getContentAsString();
        String token = "Bearer " + JsonPath.read(body, "$.accessToken");
        mockMvc.perform(get("/api/v1/admin/backups").header("Authorization", token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/backups").header("Authorization", token))
                .andExpect(status().isForbidden());
    }
}
