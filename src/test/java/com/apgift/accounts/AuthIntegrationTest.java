package com.apgift.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.security.JwtService;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * End-to-end auth tests against an isolated PostgreSQL test database. Each test runs in a
 * transaction that is rolled back, so no data is kept.
 *
 * <p>Runs only when TEST_DB_URL (plus TEST_DB_USERNAME / TEST_DB_PASSWORD) is set, and refuses
 * to run against Neon so the shared database is never touched. The JWT secret is random per run.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1).*")
class AuthIntegrationTest {

    private static final String PASSWORD = "Teddy2026pass";

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DB_URL");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
        registry.add("app.security.jwt.secret", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
        registry.add("app.security.owner.email", () -> "");
        registry.add("app.security.owner.password", () -> "");
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtEncoder jwtEncoder;
    @Autowired
    private com.apgift.accounts.security.SecurityProperties securityProperties;

    private static String registerJson(String email, String phone, String password) {
        return """
                {"fullName":"Nimal Perera","email":"%s","phone":"%s","password":"%s"}
                """.formatted(email, phone, password);
    }

    private ResultActions register(String email, String phone) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(registerJson(email, phone, PASSWORD)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private static String token(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private User owner() {
        return users.saveAndFlush(new User("Shop Owner", "owner@test.apgift.local", "+94770000001",
                passwordEncoder.encode(PASSWORD), UserRole.OWNER));
    }

    @Test
    void registersCustomerWithNormalizedContactsAndNoPasswordHash() throws Exception {
        register("  Nimal@Test.APGIFT.local ", "077 123 4567")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/me"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andExpect(jsonPath("$.user.email").value("nimal@test.apgift.local"))
                .andExpect(jsonPath("$.user.phone").value("+94771234567"))
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.user.status").value("ACTIVE"))
                .andExpect(jsonPath("$.user.phoneVerified").value(false))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.user.password").doesNotExist());

        User saved = users.findByEmail("nimal@test.apgift.local").orElseThrow();
        assertThat(saved.getPasswordHash()).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, saved.getPasswordHash())).isTrue();
    }

    @Test
    void rejectsDuplicateEmailIgnoringCase() throws Exception {
        register("dup@test.apgift.local", "0771111111").andExpect(status().isCreated());
        register("DUP@test.apgift.local", "0772222222")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void rejectsDuplicatePhoneInAnyFormat() throws Exception {
        register("a@test.apgift.local", "0773333333").andExpect(status().isCreated());
        register("b@test.apgift.local", "+94 77 333 3333")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PHONE_ALREADY_REGISTERED"));
    }

    @Test
    void rejectsInvalidRegistrationData() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson("not-an-email", "12345", "short")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("phone")))
                .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("password")));
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("fullName")));
    }

    @Test
    void publicRegistrationCannotCreateAnOwner() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Sneaky","email":"sneaky@test.apgift.local","phone":"0774444444",
                                 "password":"%s","role":"OWNER","status":"ACTIVE","phoneVerified":true}
                                """.formatted(PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.user.phoneVerified").value(false));
        assertThat(users.findByEmail("sneaky@test.apgift.local").orElseThrow().getRole())
                .isEqualTo(UserRole.CUSTOMER);
    }

    @Test
    void customerAndOwnerLogInThroughTheSameEndpoint() throws Exception {
        register("login@test.apgift.local", "0775555555");
        login("LOGIN@test.apgift.local", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"));
        owner();
        login("owner@test.apgift.local", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("OWNER"));
    }

    @Test
    void wrongPasswordAndUnknownEmailGetTheSameAnswer() throws Exception {
        register("wrong@test.apgift.local", "0776666666");
        login("wrong@test.apgift.local", "Wrong2026pass")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        login("nobody@test.apgift.local", PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void meReturnsOnlyTheTokenOwnersAccount() throws Exception {
        String tokenA = token(register("me-a@test.apgift.local", "0777000001"));
        register("me-b@test.apgift.local", "0777000002");

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("me-a@test.apgift.local"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        // A query parameter cannot switch to another customer's record.
        mockMvc.perform(get("/api/v1/me?userId=1&email=me-b@test.apgift.local")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(jsonPath("$.email").value("me-a@test.apgift.local"));
    }

    @Test
    void protectedEndpointsRejectMissingInvalidAndExpiredTokens() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        String valid = token(register("tamper@test.apgift.local", "0778000001"));
        String tampered = valid.substring(0, valid.length() - 4) + "AAAA";
        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());

        User user = users.findByEmail("tamper@test.apgift.local").orElseThrow();
        Clock twoHoursAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC);
        String expired = new JwtService(jwtEncoder, securityProperties, twoHoursAgo).issue(user).value();
        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminEndpointsAreOwnerOnly() throws Exception {
        String customerToken = token(register("cust@test.apgift.local", "0779000001"));
        mockMvc.perform(get("/api/v1/admin/anything").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        owner();
        String ownerToken = token(login("owner@test.apgift.local", PASSWORD));
        // Passes authorization; 404 only because no admin endpoint exists yet.
        mockMvc.perform(get("/api/v1/admin/anything").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void healthStaysPublic() throws Exception {
        mockMvc.perform(get("/api/v1/health")).andExpect(status().isOk());
    }
}
