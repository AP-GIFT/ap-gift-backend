package com.apgift.orders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Shared setup for Module 4 tests. Everything goes through the real HTTP APIs of the participating modules. */
final class OrderTestSupport {

    static final String LOCAL_ONLY = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*";
    static final String PASSWORD = "Teddy2026pass";
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R',
            1, 2};

    private OrderTestSupport() {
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
        String email = role.name().toLowerCase() + suffix + "@m4.apgift.local";
        String phone = "+9476" + "%07d".formatted(Long.parseLong(suffix));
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

    /** Creates and activates a product; returns its variant ids. */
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

    static void stock(MockMvc mvc, Account owner, long variantId, int quantity) throws Exception {
        mvc.perform(as(post("/api/v1/admin/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":%d,\"reason\":\"OPENING_STOCK\",\"unitCost\":\"400.00\"}"
                        .formatted(variantId, quantity))).andExpect(status().is2xxSuccessful());
    }

    /** Owner-approved delivery area for a unique test district; returns the area id. */
    static long area(MockMvc mvc, Account owner, String district, String charge) throws Exception {
        String body = body(mvc.perform(as(post("/api/v1/admin/settings/delivery/areas"), owner).content(
                ("{\"name\":\"%s area\",\"district\":\"%s\",\"town\":null,\"deliveryCharge\":\"%s\","
                        + "\"cakeDeliveryAllowed\":true,\"extraLeadWorkingDays\":0}").formatted(district, district,
                        charge))).andExpect(status().isCreated()));
        return num(body, "$.id");
    }

    /** Owner-approved area for one town of a district (town null = the whole district); returns the area id. */
    static long townArea(MockMvc mvc, Account owner, String district, String town, String charge) throws Exception {
        String body = body(mvc.perform(as(post("/api/v1/admin/settings/delivery/areas"), owner).content(
                ("{\"name\":\"%s area\",\"district\":\"%s\",\"town\":%s,\"deliveryCharge\":\"%s\","
                        + "\"cakeDeliveryAllowed\":true,\"extraLeadWorkingDays\":0}").formatted(
                        town == null ? district : town, district, town == null ? "null" : "\"" + town + "\"",
                        charge))).andExpect(status().isCreated()));
        return num(body, "$.id");
    }

    /** Checkout body with a new address (city + district) and an optional area id (null = let the server resolve). */
    static String checkoutJson(long revision, String city, String district, Long areaId, String date) {
        return """
                {"cartRevision":%d,
                 "customer":{"fullName":"Amaya Silva","phone":"+94 77 123 4567","email":null},
                 "recipient":{"sameAsCustomer":true},
                 "delivery":{"address":{"addressLine1":"12 Sample Lane","city":"%s","district":"%s"},
                             "areaId":%s,"date":"%s"},
                 "paymentMethod":"COD","expectedStandardSubtotal":null,"acceptPolicies":true}
                """.formatted(revision, city, district, areaId == null ? "null" : areaId.toString(), date);
    }

    /** Checkout body that uses one of the customer's saved addresses. */
    static String savedAddressCheckoutJson(long revision, long savedAddressId, Long areaId, String date) {
        return """
                {"cartRevision":%d,
                 "customer":{"fullName":"Amaya Silva","phone":"+94 77 123 4567","email":null},
                 "recipient":{"sameAsCustomer":true},
                 "delivery":{"savedAddressId":%d,"areaId":%s,"date":"%s"},
                 "paymentMethod":"COD","expectedStandardSubtotal":null,"acceptPolicies":true}
                """.formatted(revision, savedAddressId, areaId == null ? "null" : areaId.toString(), date);
    }

    static String earliestDate(MockMvc mvc, long areaId, long... variantIds) throws Exception {
        StringBuilder url = new StringBuilder("/api/v1/delivery/availability?areaId=" + areaId);
        for (long v : variantIds) {
            url.append("&variantId=").append(v);
        }
        return JsonPath.read(body(mvc.perform(get(url.toString())).andExpect(status().isOk())), "$.earliestDate");
    }

    static void addToCart(MockMvc mvc, Account customer, long variantId, int qty, String customizationJson)
            throws Exception {
        String custom = customizationJson == null ? "" : ",\"customization\":" + customizationJson;
        mvc.perform(as(post("/api/v1/cart/items"), customer)
                .content("{\"variantId\":%d,\"quantity\":%d%s}".formatted(variantId, qty, custom)))
                .andExpect(status().isOk());
    }

    static long cartRevision(MockMvc mvc, Account customer) throws Exception {
        return num(body(mvc.perform(as(get("/api/v1/cart/checkout-draft"), customer)).andExpect(status().isOk())),
                "$.cartRevision");
    }

    static String checkoutJson(long revision, String district, long areaId, String date, String method,
            String expectedSubtotal) {
        return """
                {"cartRevision":%d,
                 "customer":{"fullName":"Amaya Silva","phone":"+94 77 123 4567","email":"amaya@example.com"},
                 "recipient":{"sameAsCustomer":false,"name":"Nimali","phone":"+94 77 765 4321","giftMessage":"Happy birthday!"},
                 "delivery":{"address":{"addressLine1":"12 Sample Lane","city":"Maho","district":"%s"},
                             "areaId":%d,"date":"%s","instructions":"Call before arrival"},
                 "paymentMethod":"%s","expectedStandardSubtotal":%s,"acceptPolicies":true}
                """.formatted(revision, district, areaId, date, method,
                expectedSubtotal == null ? "null" : "\"" + expectedSubtotal + "\"");
    }

    static String body(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }
}
