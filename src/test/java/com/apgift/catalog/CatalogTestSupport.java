package com.apgift.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Helpers for catalog integration tests. They only run against a localhost TEST_DB_URL (never Neon),
 * inside rolled-back transactions.
 */
final class CatalogTestSupport {

    static final String LOCAL_ONLY = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*";
    static final String PASSWORD = "Teddy2026pass";
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R',
            1, 2};

    private CatalogTestSupport() {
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
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    static String token(MockMvc mockMvc, UserRepository users, PasswordEncoder encoder, UserRole role)
            throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + "@test.apgift.local";
        String phone = "+9477" + "%07d".formatted(Long.parseLong(suffix));
        users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    /** JSON for a product request. variants is a JSON array literal. */
    static String product(long categoryId, String name, String pricingMode, String fulfilment, boolean giftBox,
            String variants) {
        return """
                {"categoryId":%d,"name":"%s","shortDescription":"A cuddly companion","description":"Soft and huggable.",
                 "pricingMode":"%s","fulfilmentType":"%s","preparationDays":3,"giftBoxEligible":%s,"featured":false,
                 "occasions":["BIRTHDAY"],"variants":%s,"customizationFields":[]}
                """.formatted(categoryId, name, pricingMode, fulfilment, giftBox, variants);
    }
}
