package com.apgift.personalization;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers for Module 3 integration tests. They run only against a localhost TEST_DB_URL (never Neon). */
final class PersonalizationTestSupport {

    static final String LOCAL_ONLY = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*";
    static final String PASSWORD = "Teddy2026pass";
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R',
            1, 2};

    private PersonalizationTestSupport() {
    }

    static void register(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DB_URL");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
        registry.add("app.security.jwt.secret", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
        registry.add("app.security.owner.email", () -> "");
        registry.add("app.security.owner.password", () -> "");
        registry.add("app.security.rate-limit.login-per-ip", () -> "100000");
        registry.add("app.security.rate-limit.register-per-ip", () -> "100000");
        registry.add("app.personalization.guest-carts-per-hour", () -> "100000");
        registry.add("app.personalization.uploads-per-hour", () -> "100000");
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    record Account(long id, String token) {
    }

    static Account account(MockMvc mockMvc, UserRepository users, PasswordEncoder encoder, UserRole role)
            throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + "@m3.apgift.local";
        String phone = "+9475" + "%07d".formatted(Long.parseLong(suffix));
        User user = users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Account(user.getId(), JsonPath.read(body, "$.accessToken"));
    }

    /** JSON request with the CSRF marker header the frontend always sends. */
    static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder) {
        return builder.header("X-Requested-With", "XMLHttpRequest").contentType(MediaType.APPLICATION_JSON);
    }

    static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder builder, String token) {
        return json(builder).header("Authorization", "Bearer " + token);
    }

    static MockHttpServletRequestBuilder guest(MockHttpServletRequestBuilder builder, String cartToken) {
        MockHttpServletRequestBuilder b = json(builder);
        return cartToken == null ? b : b.cookie(new Cookie("apg_cart", cartToken));
    }

    /** The guest cart token set by a response, or null. */
    static String cartCookie(MvcResult result) {
        for (String header : result.getResponse().getHeaders("Set-Cookie")) {
            if (header.startsWith("apg_cart=")) {
                String value = header.substring("apg_cart=".length(), header.indexOf(';'));
                return value.isEmpty() ? "" : value;
            }
        }
        return null;
    }

    static String setCookieHeader(MvcResult result) {
        return result.getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith("apg_cart="))
                .findFirst().orElse(null);
    }

    static String product(long categoryId, String name, String pricingMode, String fulfilment, boolean giftBox,
            String variants, String fields) {
        return """
                {"categoryId":%d,"name":"%s","shortDescription":"Soft friend","description":"Soft and huggable.",
                 "pricingMode":"%s","fulfilmentType":"%s","preparationDays":2,"giftBoxEligible":%s,
                 "featured":false,"occasions":["BIRTHDAY"],"variants":%s,"customizationFields":%s}
                """.formatted(categoryId, name, pricingMode, fulfilment, giftBox, variants, fields);
    }

    /** Creates and activates a product; returns the variant ids. */
    static long[] createProduct(MockMvc mockMvc, String owner, String json) throws Exception {
        String body = mockMvc.perform(as(post("/api/v1/admin/products"), owner).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long productId = ((Number) JsonPath.read(body, "$.id")).longValue();
        mockMvc.perform(as(patch("/api/v1/admin/products/" + productId + "/status"), owner)
                .content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());
        java.util.List<Number> ids = JsonPath.read(body, "$.variants[*].id");
        return ids.stream().mapToLong(Number::longValue).toArray();
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }
}
