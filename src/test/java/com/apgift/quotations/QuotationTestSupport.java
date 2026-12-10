package com.apgift.quotations;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Shared setup for Module 5 tests. Everything goes through the real HTTP APIs of the participating modules. */
final class QuotationTestSupport {

    static final String LOCAL_ONLY = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*";
    static final String PASSWORD = "Teddy2026pass";
    static final String EMAIL_DOMAIN = "@m5.apgift.local";
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R',
            1, 2};

    private QuotationTestSupport() {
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
        registry.add("app.personalization.guest-carts-per-hour", () -> "100000");
        registry.add("app.personalization.uploads-per-hour", () -> "100000");
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    record Account(long id, String token) {
    }

    static Account account(MockMvc mvc, UserRepository users, PasswordEncoder encoder, UserRole role)
            throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + EMAIL_DOMAIN;
        String phone = "+9477" + "%07d".formatted(Long.parseLong(suffix));
        User user = users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Account(user.getId(), JsonPath.read(body, "$.accessToken"));
    }

    static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, Account a) {
        return b.header("X-Requested-With", "XMLHttpRequest").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + a.token());
    }

    static long[] product(MockMvc mvc, Account owner, long categoryId, String name, String pricingMode,
            String fulfilment, String variants, String fields) throws Exception {
        String json = """
                {"categoryId":%d,"name":"%s","shortDescription":"Soft friend","description":"Soft and huggable.",
                 "pricingMode":"%s","fulfilmentType":"%s","preparationDays":1,"giftBoxEligible":%s,
                 "featured":false,"occasions":["BIRTHDAY"],"variants":%s,"customizationFields":%s}
                """.formatted(categoryId, name, pricingMode, fulfilment, "FIXED_PRICE".equals(pricingMode), variants,
                fields);
        String body = body(mvc.perform(as(post("/api/v1/admin/products"), owner).content(json))
                .andExpect(status().isCreated()));
        long productId = num(body, "$.id");
        mvc.perform(as(patch("/api/v1/admin/products/" + productId + "/status"), owner)
                .content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());
        List<Number> ids = JsonPath.read(body, "$.variants[*].id");
        return ids.stream().mapToLong(Number::longValue).toArray();
    }

    static void stock(MockMvc mvc, Account owner, long variantId, int change, String reason) throws Exception {
        mvc.perform(as(post("/api/v1/admin/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":%d,\"reason\":\"%s\",\"unitCost\":\"400.00\"}"
                        .formatted(variantId, change, reason))).andExpect(status().is2xxSuccessful());
    }

    static long area(MockMvc mvc, Account owner, String district, String charge) throws Exception {
        String body = body(mvc.perform(as(post("/api/v1/admin/settings/delivery/areas"), owner).content(
                ("{\"name\":\"%s area\",\"district\":\"%s\",\"town\":null,\"deliveryCharge\":\"%s\","
                        + "\"cakeDeliveryAllowed\":true,\"extraLeadWorkingDays\":0}").formatted(district, district,
                        charge))).andExpect(status().isCreated()));
        return num(body, "$.id");
    }

    static String earliestDate(MockMvc mvc, long areaId, long... variantIds) throws Exception {
        StringBuilder url = new StringBuilder("/api/v1/delivery/availability?areaId=" + areaId);
        for (long v : variantIds) {
            url.append("&variantId=").append(v);
        }
        return JsonPath.read(body(mvc.perform(get(url.toString())).andExpect(status().isOk())), "$.earliestDate");
    }

    /** Places a custom request (cart with personalized mugs) and returns its order reference. */
    static String customRequest(MockMvc mvc, Account customer, long mugVariant, int qty, String district, long areaId,
            String date, String key) throws Exception {
        mvc.perform(as(post("/api/v1/cart/items"), customer)
                .content("{\"variantId\":%d,\"quantity\":%d,\"customization\":{\"name\":\"Amaya\"}}"
                        .formatted(mugVariant, qty))).andExpect(status().isOk());
        long revision = num(body(mvc.perform(as(get("/api/v1/cart/checkout-draft"), customer))
                .andExpect(status().isOk())), "$.cartRevision");
        String json = """
                {"cartRevision":%d,
                 "customer":{"fullName":"Amaya Silva","phone":"+94 77 123 4567","email":"amaya@example.com"},
                 "recipient":{"sameAsCustomer":false,"name":"Nimali","phone":"+94 77 765 4321","giftMessage":"Happy birthday!"},
                 "delivery":{"address":{"addressLine1":"12 Sample Lane","city":"Maho","district":"%s"},
                             "areaId":%d,"date":"%s","instructions":null},
                 "paymentMethod":"COD","expectedStandardSubtotal":null,"acceptPolicies":true}
                """.formatted(revision, district, areaId, date);
        String result = body(mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", key)
                .content(json)).andExpect(status().isCreated()));
        return JsonPath.read(result, "$.customRequest.reference");
    }

    static void uploadAndApproveDesign(MockMvc mvc, Account owner, Account customer, String designId)
            throws Exception {
        mvc.perform(multipart("/api/v1/admin/designs/" + designId + "/versions")
                        .file(new MockMultipartFile("file", "proof.png", "image/png", PNG)).param("note", "Proof 1")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(as(post("/api/v1/me/designs/" + designId + "/versions/1/approve"), customer).content("{}"))
                .andExpect(status().isOk());
    }

    static String body(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }
}
