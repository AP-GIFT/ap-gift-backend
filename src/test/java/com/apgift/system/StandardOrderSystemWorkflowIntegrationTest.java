package com.apgift.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Final integration (workflow A, F, E and G of the system test plan): one standard order driven only through the
 * public HTTP API across all eight modules. Guest browses and fills a cart (M2, M3), registers and signs in (M1), the
 * guest cart merges, checkout confirms the order, reserves stock and opens the payment obligation (M4, M6, M7, M8
 * date and charge), the owner prepares and hands the parcel to a courier (M8 to M4, stock issued by M6), records the
 * courier cost and the cash collected (M7), and the delivered order is completed, tracked and reported. Security
 * checks run along the way. Rolled back after the test; only an isolated localhost PostgreSQL is accepted.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class StandardOrderSystemWorkflowIntegrationTest {

    private static final String PASSWORD = "Teddy2026pass";
    private static final String ADMIN = "/api/v1/admin";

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
        registry.add("app.security.rate-limit.register-per-ip", () -> "100000");
        registry.add("app.personalization.guest-carts-per-hour", () -> "100000");
        registry.add("app.messaging.sms-provider", () -> "dev-log");
        registry.add("app.messaging.email-provider", () -> "dev-log");
        registry.add("app.delivery.tracking.lookups-per-ip-per15-min", () -> "100000");
        registry.add("app.delivery.tracking.confirms-per-ip-per15-min", () -> "100000");
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private JdbcTemplate jdbc;

    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void standardOrderRunsFromGuestBrowsingToCompletedTrackedAndReportedOrder() throws Exception {
        String n = Long.toString(System.nanoTime());
        String owner = existingAccount(UserRole.OWNER);
        String other = existingAccount(UserRole.CUSTOMER);

        // --- owner prepares the catalog, stock and delivery area (M2, M6, M8 Part A)
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String product = body(mvc.perform(as(post(ADMIN + "/products"), owner).content("""
                {"categoryId":%d,"name":"System Bear %s","shortDescription":"Soft friend",
                 "description":"Soft and huggable.","pricingMode":"FIXED_PRICE","fulfilmentType":"STOCKED",
                 "preparationDays":1,"giftBoxEligible":true,"featured":false,"occasions":["BIRTHDAY"],
                 "variants":[{"color":"Pink","price":"2200.00"}],"customizationFields":[]}
                """.formatted(category, n))).andExpect(status().isCreated()));
        long productId = num(product, "$.id");
        long bear = num(product, "$.variants[0].id");
        String slug = JsonPath.read(product, "$.slug");
        mvc.perform(as(patch(ADMIN + "/products/" + productId + "/status"), owner).content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(post(ADMIN + "/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":5,\"reason\":\"OPENING_STOCK\",\"unitCost\":\"400.00\"}"
                        .formatted(bear))).andExpect(status().is2xxSuccessful());
        String district = "SYS" + n.substring(n.length() - 7);
        long areaId = num(body(mvc.perform(as(post(ADMIN + "/settings/delivery/areas"), owner).content(
                ("{\"name\":\"%s area\",\"district\":\"%s\",\"town\":null,\"deliveryCharge\":\"300.00\","
                        + "\"cakeDeliveryAllowed\":false,\"extraLeadWorkingDays\":0}").formatted(district, district)))
                .andExpect(status().isCreated())), "$.id");

        // --- guest browses, sees availability but never stock quantities, and fills a cart (M2, M3)
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(status().isOk())
                .andExpect(jsonPath("$.variants[0].price").value("2200.00"))
                .andExpect(jsonPath("$.variants[0].onHand").doesNotExist());
        MvcResult added = mvc.perform(post("/api/v1/cart/items").header("X-Requested-With", "XMLHttpRequest")
                .contentType(MediaType.APPLICATION_JSON).content("{\"variantId\":%d,\"quantity\":2}".formatted(bear)))
                .andExpect(status().isOk()).andReturn();
        String guestCart = cartCookie(added);
        assertThat(guestCart).isNotBlank();
        String date = JsonPath.read(body(mvc.perform(get("/api/v1/delivery/availability?areaId=" + areaId
                + "&variantId=" + bear)).andExpect(status().isOk())), "$.earliestDate");

        // --- guest must sign in for checkout; registers and logs in (M1); the guest cart merges (M3)
        mvc.perform(get("/api/v1/cart/checkout-draft").cookie(new Cookie("apg_cart", guestCart)))
                .andExpect(status().isUnauthorized());
        String suffix = n.substring(n.length() - 7);
        String email = "system" + suffix + "@final.apgift.local";
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(
                "{\"fullName\":\"Amaya Silva\",\"email\":\"%s\",\"phone\":\"+9477%s\",\"password\":\"%s\"}"
                        .formatted(email, suffix, PASSWORD))).andExpect(status().isCreated());
        String customer = login(email);
        mvc.perform(as(post("/api/v1/cart/merge"), customer).cookie(new Cookie("apg_cart", guestCart)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.standardItems[0].quantity").value(2));

        // --- checkout: delivery date and charge validated, payment method validated, order confirmed (M4, M7, M8)
        long revision = num(body(mvc.perform(as(get("/api/v1/cart/checkout-draft"), customer))
                .andExpect(status().isOk())), "$.cartRevision");
        String sunday = nextSunday().toString();
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "sys-bad-date-" + n)
                .content(checkoutJson(revision, district, areaId, sunday, "COD")))
                .andExpect(status().is4xxClientError());
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "sys-bad-pay-" + n)
                .content(checkoutJson(revision, district, areaId, date, "BANK_TRANSFER")))
                .andExpect(status().is4xxClientError()); // bank transfer is off until the owner adds bank details
        String placed = body(mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "sys-" + n)
                .content(checkoutJson(revision, district, areaId, date, "COD"))).andExpect(status().isCreated()));
        String ref = JsonPath.read(placed, "$.standardOrder.reference");
        // a duplicate submission returns the same order
        String again = body(mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "sys-" + n)
                .content(checkoutJson(revision, district, areaId, date, "COD"))).andExpect(status().is2xxSuccessful()));
        assertThat((String) JsonPath.read(again, "$.standardOrder.reference")).isEqualTo(ref);
        assertThat(jdbc.queryForObject("select count(*) from orders where reference = ?", Long.class, ref)).isOne();
        mvc.perform(as(get("/api/v1/me/orders/" + ref), customer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED")).andExpect(jsonPath("$.total").value("4700.00"))
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.amountDue").value("4700.00"));
        mvc.perform(as(get("/api/v1/cart"), customer)).andExpect(jsonPath("$.standardItems.length()").value(0));
        // stock reserved by M6 (5 on hand, 2 reserved)
        assertThat(jdbc.queryForObject("select reserved_quantity from inventory_balances where variant_id = ?", Integer.class,
                bear)).isEqualTo(2);

        // --- security: other customers, anonymous callers and customers on owner routes are refused (G)
        mvc.perform(as(get("/api/v1/me/orders/" + ref), other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/me/orders/" + ref)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me/orders/" + ref).header("Authorization", "Bearer not-a-token"))
                .andExpect(status().isUnauthorized());
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/costing"), customer)).andExpect(status().isForbidden());
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/payments"), customer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/tracking/" + ref), other)).andExpect(status().isForbidden());

        // --- owner prepares and dispatches through Module 8; Module 4 moves the order and M6 issues stock
        for (String s : new String[] {"PREPARING", "READY_FOR_DISPATCH"}) {
            mvc.perform(as(patch(ADMIN + "/orders/" + ref + "/status"), owner).content("{\"status\":\"" + s + "\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(as(post(ADMIN + "/deliveries"), owner).content("{\"orderReference\":\"" + ref + "\"}"))
                .andExpect(status().isCreated());
        String d = ADMIN + "/deliveries/" + ref;
        long courier = num(body(mvc.perform(as(post(ADMIN + "/couriers"), owner).content(
                "{\"name\":\"System Courier %s\",\"contactPhone\":\"0112345678\"}".formatted(n)))
                .andExpect(status().isCreated())), "$.id");
        mvc.perform(as(put(d + "/courier"), owner).content("{\"courierId\":%d,\"trackingReference\":\"SC-%s\"}"
                .formatted(courier, n))).andExpect(status().isOk());
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"HANDED_TO_COURIER\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.row.orderStatus").value("DISPATCHED"));
        assertThat(jdbc.queryForObject("select on_hand_quantity from inventory_balances where variant_id = ?", Integer.class,
                bear)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select reserved_quantity from inventory_balances where variant_id = ?", Integer.class,
                bear)).isZero();
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"350.00\"}")).andExpect(status().isOk());

        // --- customer tracks the order while signed in (customer-safe view only)
        mvc.perform(as(get("/api/v1/tracking/" + ref), customer)).andExpect(status().isOk());

        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"OUT_FOR_DELIVERY\"}")).andExpect(status().isOk());
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"DELIVERED\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.orderStatus").value("COMPLETED"));

        // --- finance: cash on delivery recorded once (idempotent), order paid, costing and reports (M7, M8)
        String cash = "{\"method\":\"COD\",\"amount\":\"4700.00\",\"receivedOn\":\"%s\",\"reference\":null,"
                + "\"notes\":\"Collected by courier\",\"idempotencyKey\":null}";
        for (int i = 0; i < 2; i++) {
            mvc.perform(as(post(ADMIN + "/orders/" + ref + "/payments"), owner).header("Idempotency-Key", "sys-cash-" + n)
                    .content(cash.formatted(today))).andExpect(status().is2xxSuccessful());
        }
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/payments"), owner))
                .andExpect(jsonPath("$.summary.status").value("PAID"))
                .andExpect(jsonPath("$.summary.outstanding").value("0.00"));
        mvc.perform(as(get("/api/v1/me/orders/" + ref), customer)).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.payment.status").value("PAID"));
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/costing"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sales.salesValue").value("4700.00"))
                .andExpect(jsonPath("$.components[2].component").value("COURIER"))
                .andExpect(jsonPath("$.components[2].actual").value("350.00"));
        mvc.perform(as(get(ADMIN + "/reports/sales").param("from", today.minusDays(1).toString())
                .param("to", today.plusDays(60).toString()), owner)).andExpect(status().isOk());
        mvc.perform(as(get(ADMIN + "/reports/financial"), owner)).andExpect(status().isOk());
        mvc.perform(as(get(ADMIN + "/dashboard"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveries.status").value("AVAILABLE"));
        mvc.perform(as(get(ADMIN + "/exports/orders"), owner)).andExpect(status().isOk());
        mvc.perform(as(get(ADMIN + "/exports/orders"), customer)).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- helpers

    private LocalDate nextSunday() {
        LocalDate d = today.plusDays(8);
        while (d.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    private static String checkoutJson(long revision, String district, long areaId, String date, String method) {
        return """
                {"cartRevision":%d,
                 "customer":{"fullName":"Amaya Silva","phone":"+94 77 123 4567","email":"amaya@example.com"},
                 "recipient":{"sameAsCustomer":false,"name":"Nimali","phone":"+94 77 765 4321","giftMessage":null},
                 "delivery":{"address":{"addressLine1":"12 Sample Lane","city":"Maho","district":"%s"},
                             "areaId":%d,"date":"%s","instructions":null},
                 "paymentMethod":"%s","expectedStandardSubtotal":"4400.00","acceptPolicies":true}
                """.formatted(revision, district, areaId, date, method);
    }

    private String existingAccount(UserRole role) throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + "@final.apgift.local";
        users.saveAndFlush(new User("Test " + role, email, "+9471" + "%07d".formatted(Long.parseLong(suffix)),
                encoder.encode(PASSWORD), role));
        return login(email);
    }

    private String login(String email) throws Exception {
        String body = body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()));
        return JsonPath.read(body, "$.accessToken");
    }

    private static String cartCookie(MvcResult result) {
        for (String header : result.getResponse().getHeaders("Set-Cookie")) {
            if (header.startsWith("apg_cart=")) {
                return header.substring("apg_cart=".length(), header.indexOf(';'));
            }
        }
        return null;
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String token) {
        return b.header("X-Requested-With", "XMLHttpRequest").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token);
    }

    private static String body(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    private static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }
}
