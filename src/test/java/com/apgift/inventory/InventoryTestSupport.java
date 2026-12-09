package com.apgift.inventory;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers for Module 6 integration tests. They run only against a localhost TEST_DB_URL (never Neon). */
final class InventoryTestSupport {

    static final String LOCAL_ONLY = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*";
    static final String PASSWORD = "Teddy2026pass";

    private InventoryTestSupport() {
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
        String email = role.name().toLowerCase() + suffix + "@inv.apgift.local";
        String phone = "+9476" + "%07d".formatted(Long.parseLong(suffix));
        users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON);
    }

    /** Product JSON for the catalog admin API. */
    static String product(long categoryId, String name, String fulfilment, String variants) {
        return """
                {"categoryId":%d,"name":"%s","shortDescription":"Soft friend","description":"Soft and huggable.",
                 "pricingMode":"FIXED_PRICE","fulfilmentType":"%s","preparationDays":2,"giftBoxEligible":false,
                 "featured":false,"occasions":["BIRTHDAY"],"variants":%s,"customizationFields":[]}
                """.formatted(categoryId, name, fulfilment, variants);
    }

    static long id(ResultActions result, String path) throws Exception {
        Number n = JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
        return n.longValue();
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }
}
