package com.apgift.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.messaging.DevMessageOutbox;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Module 1 end-to-end tests against an isolated local PostgreSQL database: refresh sessions,
 * logout and revocation, rate limits, password change and recovery, phone verification,
 * profile, address ownership, business settings, policies, uploads and the audit log.
 * Each test runs in a rolled-back transaction.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = IsolatedDatabase.LOCAL_ONLY)
class AccountsModuleIntegrationTest {

    private static final String PASSWORD = "Teddy2026pass";
    private static final String COOKIE = "apg_refresh";
    private static final Pattern REFRESH_COOKIE = Pattern.compile(COOKIE + "=([^;]*)");

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        IsolatedDatabase.register(registry, System.getenv("TEST_DB_URL"));
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private DevMessageOutbox outbox;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    /** Changes rows directly (to simulate time passing) and drops cached entities. */
    private void sql(String statement, Object... args) {
        entityManager.flush();
        jdbc.update(statement, args);
        entityManager.clear();
    }

    // ---------- helpers ----------

    private record Session(String accessToken, String refreshToken, long userId) {
    }

    private Session register(String email, String phone) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Amaya Silva","email":"%s","phone":"%s","password":"%s"}
                                """.formatted(email, phone, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        return session(result);
    }

    private ResultActions login(String identifier, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(identifier, password)));
    }

    private static Session session(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        String setCookie = String.join("\n", result.getResponse().getHeaders("Set-Cookie"));
        Matcher m = REFRESH_COOKIE.matcher(setCookie);
        String refresh = m.find() ? m.group(1) : null;
        Number id = JsonPath.read(body, "$.user.id");
        return new Session(JsonPath.read(body, "$.accessToken"), refresh, id.longValue());
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, Session s) {
        return builder.header("Authorization", "Bearer " + s.accessToken());
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest")
                .cookie(new Cookie(COOKIE, refreshToken)));
    }

    private Session owner() throws Exception {
        users.saveAndFlush(new User("Shop Owner", "owner@test.apgift.local", "+94770000001",
                passwordEncoder.encode(PASSWORD), UserRole.OWNER));
        return session(login("owner@test.apgift.local", PASSWORD).andExpect(status().isOk()).andReturn());
    }

    private String lastCode(String phone) {
        Matcher m = Pattern.compile("(\\d{6})").matcher(outbox.lastMessageTo(phone).orElseThrow());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    // ---------- sessions, refresh and logout ----------

    @Test
    void loginSetsHttpOnlyRefreshCookieAndAcceptsPhoneNumber() throws Exception {
        register("cookie@test.apgift.local", "0771000001");
        MvcResult result = login("077 100 0001", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("cookie@test.apgift.local"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains(COOKIE + "=").contains("HttpOnly").contains("SameSite=Lax")
                .contains("Path=/api/v1/auth");
        // The older {"email": ...} body is still accepted.
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"cookie@test.apgift.local\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isOk());
    }

    @Test
    void refreshRotatesTokenAndDetectsReuse() throws Exception {
        Session s = register("rotate@test.apgift.local", "0771000002");
        Session second = session(refresh(s.refreshToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty()).andReturn());
        assertThat(second.refreshToken()).isNotEqualTo(s.refreshToken());
        mockMvc.perform(auth(get("/api/v1/me"), second)).andExpect(status().isOk());

        // Re-using the old token right away (another tab) is a conflict, not theft.
        refresh(s.refreshToken()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFRESH_CONFLICT"));
        // After the grace period it is treated as theft: the whole session is revoked.
        sql("update auth_sessions set rotated_at = rotated_at - interval '5 minutes' where user_id = ?",
                s.userId());
        refresh(s.refreshToken()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        refresh(second.refreshToken()).andExpect(status().isUnauthorized());
        mockMvc.perform(auth(get("/api/v1/me"), second)).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshAndLogoutRequireTheCsrfHeaderAndAllowedOrigin() throws Exception {
        Session s = register("csrf@test.apgift.local", "0771000003");
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, s.refreshToken())))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
        mockMvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "https://evil.example").cookie(new Cookie(COOKIE, s.refreshToken())))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/auth/logout").cookie(new Cookie(COOKIE, s.refreshToken())))
                .andExpect(status().isForbidden());
        refresh("not-a-real-token").andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesSessionServerSideImmediately() throws Exception {
        Session s = register("logout@test.apgift.local", "0771000004");
        mockMvc.perform(auth(get("/api/v1/me"), s)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/auth/logout").header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(COOKIE, s.refreshToken())))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        // The access token has not expired yet, but its session has ended.
        mockMvc.perform(auth(get("/api/v1/me"), s)).andExpect(status().isUnauthorized());
        refresh(s.refreshToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void sessionsCanBeListedAndRevoked() throws Exception {
        Session a = register("multi@test.apgift.local", "0771000005");
        Session b = session(login("multi@test.apgift.local", PASSWORD).andReturn());
        String body = mockMvc.perform(auth(get("/api/v1/me/sessions"), a)).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2))).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<Boolean>>read(body, "$[*].current")).containsExactlyInAnyOrder(true, false);
        mockMvc.perform(auth(post("/api/v1/me/sessions/revoke-others"), a)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revoked").value(1));
        mockMvc.perform(auth(get("/api/v1/me"), b)).andExpect(status().isUnauthorized());
        mockMvc.perform(auth(get("/api/v1/me"), a)).andExpect(status().isOk());
    }

    @Test
    void disabledAccountLosesAccessImmediately() throws Exception {
        Session s = register("disabled@test.apgift.local", "0771000006");
        sql("update users set status = 'DISABLED' where id = ?", s.userId());
        mockMvc.perform(auth(get("/api/v1/me/addresses"), s)).andExpect(status().isUnauthorized());
    }

    // ---------- rate limiting ----------

    @Test
    void repeatedFailedLoginsLockTheAccountTemporarily() throws Exception {
        register("lock@test.apgift.local", "0771000007");
        for (int i = 0; i < 5; i++) {
            login("lock@test.apgift.local", "Wrong2026pass").andExpect(status().isUnauthorized());
        }
        login("lock@test.apgift.local", PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_LOGIN_ATTEMPTS"));
        // Unknown accounts are limited the same way (no account enumeration).
        for (int i = 0; i < 5; i++) {
            login("ghost@test.apgift.local", "Wrong2026pass").andExpect(status().isUnauthorized());
        }
        login("ghost@test.apgift.local", "Wrong2026pass").andExpect(status().isTooManyRequests());
    }

    // ---------- password change and recovery ----------

    @Test
    void passwordChangeNeedsCurrentPasswordAndSignsOutOtherSessions() throws Exception {
        Session a = register("change@test.apgift.local", "0771000008");
        Session b = session(login("change@test.apgift.local", PASSWORD).andReturn());
        mockMvc.perform(auth(post("/api/v1/me/password"), a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Wrong2026pass\",\"newPassword\":\"NewTeddy2027\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
        mockMvc.perform(auth(post("/api/v1/me/password"), a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"%s\",\"newPassword\":\"short\"}".formatted(PASSWORD)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PASSWORD_TOO_WEAK"));
        mockMvc.perform(auth(post("/api/v1/me/password"), a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"%s\",\"newPassword\":\"NewTeddy2027\"}".formatted(PASSWORD)))
                .andExpect(status().isNoContent());
        mockMvc.perform(auth(get("/api/v1/me"), a)).andExpect(status().isOk());
        mockMvc.perform(auth(get("/api/v1/me"), b)).andExpect(status().isUnauthorized());
        login("change@test.apgift.local", PASSWORD).andExpect(status().isUnauthorized());
        login("change@test.apgift.local", "NewTeddy2027").andExpect(status().isOk());
    }

    @Test
    void passwordResetIsOneTimeAndRevokesAllSessions() throws Exception {
        Session s = register("reset@test.apgift.local", "0771000009");
        mockMvc.perform(post("/api/v1/auth/password/forgot").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"RESET@test.apgift.local\"}"))
                .andExpect(status().isAccepted());
        // Unknown accounts get exactly the same answer.
        mockMvc.perform(post("/api/v1/auth/password/forgot").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"nobody@test.apgift.local\"}"))
                .andExpect(status().isAccepted());

        String mail = outbox.lastMessageTo("reset@test.apgift.local").orElseThrow();
        Matcher m = Pattern.compile("#token=([A-Za-z0-9_-]+)").matcher(mail);
        assertThat(m.find()).isTrue();
        String token = m.group(1);
        assertThat(jdbc.queryForObject("select count(*) from password_reset_tokens where token_hash = ?",
                Integer.class, token)).isZero(); // only the hash is stored

        mockMvc.perform(post("/api/v1/auth/password/reset").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"Reset2027pass\"}".formatted(token)))
                .andExpect(status().isNoContent());
        mockMvc.perform(auth(get("/api/v1/me"), s)).andExpect(status().isUnauthorized());
        refresh(s.refreshToken()).andExpect(status().isUnauthorized());
        login("reset@test.apgift.local", "Reset2027pass").andExpect(status().isOk());
        // The link works only once.
        mockMvc.perform(post("/api/v1/auth/password/reset").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"Again2027pass\"}".formatted(token)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESET_TOKEN_INVALID"));
    }

    @Test
    void expiredResetTokenIsRejected() throws Exception {
        register("expired-reset@test.apgift.local", "0771000010");
        mockMvc.perform(post("/api/v1/auth/password/forgot").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"expired-reset@test.apgift.local\"}")).andExpect(status().isAccepted());
        Matcher m = Pattern.compile("#token=([A-Za-z0-9_-]+)")
                .matcher(outbox.lastMessageTo("expired-reset@test.apgift.local").orElseThrow());
        assertThat(m.find()).isTrue();
        sql("update password_reset_tokens set expires_at = now() - interval '1 minute'");
        mockMvc.perform(post("/api/v1/auth/password/reset").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"Reset2027pass\"}".formatted(m.group(1))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESET_TOKEN_INVALID"));
    }

    // ---------- phone verification ----------

    @Test
    void phoneVerificationWithAttemptLimitAndResendCooldown() throws Exception {
        Session s = register("verify@test.apgift.local", "0771000011");
        mockMvc.perform(auth(post("/api/v1/me/phone-verification"), s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryChannel").value("DEV_LOG"))
                .andExpect(jsonPath("$.maskedPhone").value("+94 7X XXX XX11"))
                .andExpect(jsonPath("$.attemptsRemaining").value(5));
        String code = lastCode("+94771000011");
        assertThat(jdbc.queryForObject("select code_hash from phone_verification_challenges where user_id = ?",
                String.class, s.userId())).doesNotContain(code);

        mockMvc.perform(auth(post("/api/v1/me/phone-verification"), s))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("VERIFICATION_RESEND_TOO_SOON"));

        String wrong = code.equals("000000") ? "111111" : "000000";
        mockMvc.perform(auth(post("/api/v1/me/phone-verification/confirm"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\"}".formatted(wrong)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VERIFICATION_CODE_INVALID"));
        mockMvc.perform(auth(post("/api/v1/me/phone-verification/confirm"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\"}".formatted(code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneVerified").value(true));
    }

    @Test
    void verificationCodesExpireAndLockAfterFiveWrongAttempts() throws Exception {
        Session s = register("verify-lock@test.apgift.local", "0771000012");
        mockMvc.perform(auth(post("/api/v1/me/phone-verification"), s)).andExpect(status().isOk());
        String code = lastCode("+94771000012");
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(auth(post("/api/v1/me/phone-verification/confirm"), s)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"%s\"}".formatted(wrong)))
                    .andExpect(jsonPath("$.code").value("VERIFICATION_CODE_INVALID"));
        }
        mockMvc.perform(auth(post("/api/v1/me/phone-verification/confirm"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\"}".formatted(wrong)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("VERIFICATION_LOCKED"));
        // Even the right code no longer works for this challenge.
        mockMvc.perform(auth(post("/api/v1/me/phone-verification/confirm"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\"}".formatted(code)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VERIFICATION_NOT_FOUND"));

        // A new code after the cool-down, which then expires.
        sql("update phone_verification_challenges set created_at = created_at - interval '2 minutes' "
                + "where user_id = ?", s.userId());
        mockMvc.perform(auth(post("/api/v1/me/phone-verification"), s)).andExpect(status().isOk());
        String second = lastCode("+94771000012");
        sql("update phone_verification_challenges set expires_at = now() - interval '1 second' "
                + "where user_id = ? and consumed_at is null and invalidated_at is null", s.userId());
        mockMvc.perform(auth(post("/api/v1/me/phone-verification/confirm"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\"}".formatted(second)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
    }

    // ---------- profile ----------

    @Test
    void profileUpdateProtectsEmailAndPhoneChanges() throws Exception {
        Session s = register("profile@test.apgift.local", "0771000013");
        mockMvc.perform(auth(patch("/api/v1/me"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Amaya Perera\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Amaya Perera"));
        mockMvc.perform(auth(patch("/api/v1/me"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new-profile@test.apgift.local\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_REQUIRED"));
        register("taken@test.apgift.local", "0771000014");
        mockMvc.perform(auth(patch("/api/v1/me"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0771000014\",\"currentPassword\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PHONE_ALREADY_REGISTERED"));
        sql("update users set phone_verified = true where id = ?", s.userId());
        mockMvc.perform(auth(patch("/api/v1/me"), s).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0771000099\",\"currentPassword\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("+94771000099"))
                .andExpect(jsonPath("$.phoneVerified").value(false));
    }

    // ---------- addresses ----------

    private static String address(String label, boolean makeDefault) {
        return """
                {"label":"%s","recipientName":"Amaya Silva","recipientPhone":"0771234567",
                 "addressLine1":"12 Sample Lane","city":"Maho","district":"Kurunegala","postalCode":"60600",
                 "makeDefault":%s}
                """.formatted(label, makeDefault);
    }

    @Test
    void addressesAreScopedToTheirOwner() throws Exception {
        Session a = register("addr-a@test.apgift.local", "0771000015");
        Session b = register("addr-b@test.apgift.local", "0771000016");
        String body = mockMvc.perform(auth(post("/api/v1/me/addresses"), a).contentType(MediaType.APPLICATION_JSON)
                        .content(address("Home", false)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isDefault").value(true)) // the first address becomes the default
                .andExpect(jsonPath("$.recipientPhone").value("+94771234567"))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        mockMvc.perform(auth(get("/api/v1/me/addresses/" + id), b)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));
        mockMvc.perform(auth(put("/api/v1/me/addresses/" + id), b).contentType(MediaType.APPLICATION_JSON)
                .content(address("Hacked", false))).andExpect(status().isNotFound());
        mockMvc.perform(auth(delete("/api/v1/me/addresses/" + id), b)).andExpect(status().isNotFound());
        mockMvc.perform(auth(get("/api/v1/me/addresses"), b)).andExpect(jsonPath("$", hasSize(0)));

        String second = mockMvc.perform(auth(post("/api/v1/me/addresses"), a).contentType(MediaType.APPLICATION_JSON)
                        .content(address("Office", true)))
                .andExpect(jsonPath("$.isDefault").value(true)).andReturn().getResponse().getContentAsString();
        long secondId = ((Number) JsonPath.read(second, "$.id")).longValue();
        mockMvc.perform(auth(get("/api/v1/me/addresses"), a))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].label").value("Office"))
                .andExpect(jsonPath("$[1].isDefault").value(false));
        mockMvc.perform(auth(delete("/api/v1/me/addresses/" + secondId), a)).andExpect(status().isNoContent());
        mockMvc.perform(auth(get("/api/v1/me/addresses"), a)).andExpect(jsonPath("$[0].isDefault").value(true));

        mockMvc.perform(auth(post("/api/v1/me/addresses"), a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"\",\"recipientPhone\":\"123\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(auth(get("/api/v1/me/addresses/options"), a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxAddresses").value(10))
                .andExpect(jsonPath("$.districts", hasSize(25)));

        mockMvc.perform(auth(get("/api/v1/me/summary"), a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.savedAddressCount").value(1))
                .andExpect(jsonPath("$.maxAddresses").value(10))
                .andExpect(jsonPath("$.activeSessionCount").value(1));
    }

    @Test
    void ownerCannotUseCustomerAddressEndpoints() throws Exception {
        Session owner = owner();
        mockMvc.perform(auth(get("/api/v1/me/addresses"), owner)).andExpect(status().isForbidden());
    }

    // ---------- business settings, policies, files, audit ----------

    @Test
    void publicBusinessInfoShowsOnlyPublishedEntries() throws Exception {
        mockMvc.perform(get("/api/v1/business"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessName").value("AP Gift and Teddy Bears"))
                .andExpect(jsonPath("$.contactPhone").value("+94760399105"))
                .andExpect(jsonPath("$.whatsappNumber").value("+94760399105"))
                .andExpect(jsonPath("$.faqs", hasSize(4)))
                .andExpect(jsonPath("$.policies", hasSize(0))); // drafts are not public
    }

    @Test
    void ownerManagesBusinessProfileAndPolicies() throws Exception {
        Session customer = register("cust-settings@test.apgift.local", "0771000017");
        mockMvc.perform(auth(get("/api/v1/admin/settings/business"), customer)).andExpect(status().isForbidden());

        Session owner = owner();
        String body = mockMvc.perform(auth(get("/api/v1/admin/settings/business"), owner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int version = ((Number) JsonPath.read(body, "$.version")).intValue();
        String update = """
                {"businessName":"AP Gift and Teddy Bears","description":"Gifts","shopAddress":"Public Market, Maho",
                 "contactPhone":"0371234567","whatsappNumber":"077 123 4567","email":"hello@apgift.example",
                 "facebookUrl":"https://facebook.com/apgift","openingHours":"Mon-Sat 9.00-18.00","version":%d}
                """;
        mockMvc.perform(auth(put("/api/v1/admin/settings/business"), owner).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.whatsappNumber").value("+94771234567"));
        mockMvc.perform(auth(put("/api/v1/admin/settings/business"), owner).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(version)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_DATA"));
        mockMvc.perform(get("/api/v1/business")).andExpect(jsonPath("$.contactPhone").value("+94371234567"));

        String policies = mockMvc.perform(auth(get("/api/v1/admin/settings/policies"), owner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Number privacyId = JsonPath.<java.util.List<Number>>read(policies, "$[?(@.slug=='privacy')].id").getFirst();
        mockMvc.perform(auth(put("/api/v1/admin/settings/policies/" + privacyId), owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slug":"privacy","category":"POLICY","title":"Privacy notice",
                                 "content":"Approved privacy text.","displayOrder":10,"published":true}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        mockMvc.perform(get("/api/v1/business")).andExpect(jsonPath("$.policies", hasSize(1)))
                .andExpect(jsonPath("$.policies[0].content").value("Approved privacy text."));

        mockMvc.perform(auth(get("/api/v1/admin/audit-events?action=POLICY_UPDATED"), owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].targetId").value(privacyId.toString()));
    }

    @Test
    void logoUploadChecksRealFileTypeAndServesPublicly() throws Exception {
        Session owner = owner();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R', 1, 2};
        MockMultipartFile fake = new MockMultipartFile("file", "logo.png", "image/png",
                "<script>alert(1)</script>".getBytes());
        mockMvc.perform(multipart("/api/v1/admin/settings/business/logo").file(fake)
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED"));

        String body = mockMvc.perform(multipart("/api/v1/admin/settings/business/logo")
                        .file(new MockMultipartFile("file", "../../logo.png", "text/plain", png))
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(body, "$.logoUrl");
        assertThat(url).startsWith("/api/v1/files/");
        mockMvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mockMvc.perform(get("/api/v1/files/" + java.util.UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void capabilitiesDescribeDevelopmentAdaptersHonestly() throws Exception {
        mockMvc.perform(get("/api/v1/auth/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneVerificationChannel").value("DEV_LOG"))
                .andExpect(jsonPath("$.passwordResetChannel").value("DEV_LOG"))
                .andExpect(jsonPath("$.accessTokenLifetimeSeconds").value(900));
    }
}
