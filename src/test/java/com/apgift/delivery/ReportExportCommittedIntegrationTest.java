package com.apgift.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Exports run here WITHOUT a test-wide transaction, exactly as in the running app. The transactional Part B test
 * hid a bug: the export ran in a read-only transaction, so its audit insert failed and every export returned 500.
 * Committed rows (the owner, its sessions and audit events) are removed in {@link #cleanUp()}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class ReportExportCommittedIntegrationTest {

    private static final String PASSWORD = "Teddy2026pass";
    private static final String EMAIL_DOMAIN = "@export.apgift.local";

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
        registry.add("app.security.rate-limit.login-per-ip", () -> "100000");
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private JdbcTemplate jdbc;

    private String token;
    private long ownerId;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = "owner" + suffix + EMAIL_DOMAIN;
        ownerId = users.saveAndFlush(new User("Test OWNER", email, "+9477" + "%07d".formatted(Long.parseLong(suffix)),
                encoder.encode(PASSWORD), UserRole.OWNER)).getId();
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        token = JsonPath.read(body, "$.accessToken");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from audit_events where actor_user_id = ?", ownerId);
        jdbc.update("delete from auth_sessions where user_id = ?", ownerId);
        jdbc.update("delete from users where id = ?", ownerId);
    }

    @Test
    void everyReportExportDownloadsOutsideATestTransactionAndIsAudited() throws Exception {
        LocalDate today = LocalDate.now();
        String[] types = {"orders", "sales", "deliveries", "inventory", "financial", "order-profit"};
        for (String type : types) {
            mvc.perform(get("/api/v1/admin/exports/" + type).param("from", today.withDayOfMonth(1).toString())
                            .param("to", today.toString()).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/csv"))
                    .andExpect(header().string("Content-Disposition", containsString("attachment")));
        }
        assertThat(jdbc.queryForObject(
                "select count(*) from audit_events where action = 'DATA_EXPORTED' and actor_user_id = ?",
                Long.class, ownerId)).isEqualTo(types.length);
    }
}
