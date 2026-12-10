package com.apgift.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.messaging.DevMessageOutbox;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Module 8 Part B end-to-end tests (delivery records, Module 4 events, courier costing, secure tracking, reports and
 * CSV exports) through the real modules on an isolated local PostgreSQL database. Each test is rolled back. Never runs
 * against a remote database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class DeliveryPartBIntegrationTest {

    private static final String PASSWORD = "Teddy2026pass";
    private static final String ADMIN = "/api/v1/admin";
    private static final String ORDER_PHONE = "+94771234567";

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
    private DevMessageOutbox outbox;
    @Autowired
    private JdbcTemplate jdbc;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    private record Account(long id, String token) {
    }

    private Account owner;
    private Account customer;
    private Account other;
    private long bear;
    private long areaId;
    private String district;
    private String date;
    private String n;
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));

    @BeforeEach
    void setUp() throws Exception {
        owner = account(UserRole.OWNER);
        customer = account(UserRole.CUSTOMER);
        other = account(UserRole.CUSTOMER);
        n = Long.toString(System.nanoTime());
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String product = body(mvc.perform(as(post(ADMIN + "/products"), owner).content("""
                {"categoryId":%d,"name":"Delivery Bear %s","shortDescription":"Soft friend",
                 "description":"Soft and huggable.","pricingMode":"FIXED_PRICE","fulfilmentType":"STOCKED",
                 "preparationDays":1,"giftBoxEligible":true,"featured":false,"occasions":["BIRTHDAY"],
                 "variants":[{"color":"Pink","price":"2200.00"}],"customizationFields":[]}
                """.formatted(category, n))).andExpect(status().isCreated()));
        long productId = num(product, "$.id");
        bear = num(product, "$.variants[0].id");
        mvc.perform(as(patch(ADMIN + "/products/" + productId + "/status"), owner)
                .content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());
        mvc.perform(as(post(ADMIN + "/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":10,\"reason\":\"OPENING_STOCK\",\"unitCost\":\"400.00\"}"
                        .formatted(bear))).andExpect(status().is2xxSuccessful());
        district = "M8B" + n.substring(n.length() - 7);
        areaId = num(body(mvc.perform(as(post(ADMIN + "/settings/delivery/areas"), owner).content(
                ("{\"name\":\"%s area\",\"district\":\"%s\",\"town\":null,\"deliveryCharge\":\"300.00\","
                        + "\"cakeDeliveryAllowed\":true,\"extraLeadWorkingDays\":0}").formatted(district, district)))
                .andExpect(status().isCreated())), "$.id");
        date = JsonPath.read(body(mvc.perform(get("/api/v1/delivery/availability?areaId=" + areaId + "&variantId="
                + bear)).andExpect(status().isOk())), "$.earliestDate");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------- delivery lifecycle and Module 4 events

    @Test
    void deliveryHandoffAndDeliverySendEventsToOrdersAndKeepStatusesSeparate() throws Exception {
        String ref = checkout("del-1-" + n);
        String d = ADMIN + "/deliveries/" + ref;
        // listed before a record exists, scheduled from the order's confirmed date
        mvc.perform(as(get(ADMIN + "/deliveries").param("q", ref), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].orderReference").value(ref))
                .andExpect(jsonPath("$.rows[0].recordCreated").value(false));
        mvc.perform(as(post(ADMIN + "/deliveries"), owner).content("{\"orderReference\":\"" + ref + "\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.row.deliveryStatus").value("SCHEDULED"))
                .andExpect(jsonPath("$.row.requestedDate").value(date));
        // a Sunday or a date inside the lead time is refused by the Part A rules
        LocalDate sunday = today.plusDays(7 - today.getDayOfWeek().getValue() % 7 + 7);
        while (sunday.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
            sunday = sunday.plusDays(1);
        }
        mvc.perform(as(put(d + "/schedule"), owner).content("{\"confirmedDate\":\"" + sunday + "\"}"))
                .andExpect(status().isUnprocessableEntity());
        // re-saving the order's own confirmed date is always accepted (settings changes never invalidate it)
        mvc.perform(as(put(d + "/schedule"), owner).content("{\"confirmedDate\":\"" + date + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.row.confirmedDate").value(date));
        // handoff needs a courier, then a packed order
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"HANDED_TO_COURIER\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COURIER_REQUIRED"));
        long courier = courier("Prompt " + n);
        mvc.perform(as(put(d + "/courier"), owner).content(
                "{\"courierId\":%d,\"trackingReference\":\"PR-%s\"}".formatted(courier, n)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.row.courierName").value("Prompt " + n));
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"HANDED_TO_COURIER\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ORDER_NOT_READY"));
        for (String s : new String[] {"PREPARING", "READY_FOR_DISPATCH"}) {
            mvc.perform(as(patch(ADMIN + "/orders/" + ref + "/status"), owner).content("{\"status\":\"" + s + "\"}"))
                    .andExpect(status().isOk());
        }
        // invalid jumps are refused
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DELIVERY_TRANSITION_NOT_ALLOWED"));
        mvc.perform(as(post(d + "/status"), owner).content(
                "{\"status\":\"HANDED_TO_COURIER\",\"internalNote\":\"Paid cash at counter\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.row.deliveryStatus").value("HANDED_TO_COURIER"))
                .andExpect(jsonPath("$.row.orderStatus").value("DISPATCHED"));
        // Module 4 moved the main order and issued stock (on hand 10 - 2)
        mvc.perform(as(get(ADMIN + "/orders/" + ref), owner)).andExpect(jsonPath("$.order.status").value("DISPATCHED"));
        mvc.perform(as(get(ADMIN + "/orders/" + ref), owner)).andExpect(jsonPath("$.owner.stockIssued").value(true));
        // delivery issues do not change the order status
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"DELAYED\"}")).andExpect(status().isOk());
        mvc.perform(as(get(ADMIN + "/orders/" + ref), owner)).andExpect(jsonPath("$.order.status").value("DISPATCHED"));
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"OUT_FOR_DELIVERY\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"DELIVERED\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.orderStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.allowedStatuses.length()").value(0));
        mvc.perform(as(post(d + "/status"), owner).content("{\"status\":\"RETURNED\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DELIVERY_CLOSED"));
        // history keeps every step (including the re-saved schedule)
        mvc.perform(as(get(d), owner)).andExpect(jsonPath("$.events.length()").value(7));
        // customers never reach delivery management
        mvc.perform(as(get(ADMIN + "/deliveries"), customer)).andExpect(status().isForbidden());
    }

    @Test
    void cancelledOrderClosesTheDeliveryRecord() throws Exception {
        String ref = checkout("del-2-" + n);
        mvc.perform(as(post(ADMIN + "/deliveries"), owner).content("{\"orderReference\":\"" + ref + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(as(post(ADMIN + "/orders/" + ref + "/cancel"), owner).content("{\"reason\":\"Customer asked\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(get(ADMIN + "/deliveries/" + ref), owner))
                .andExpect(jsonPath("$.row.deliveryStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.allowedStatuses[0]").value("CANCELLED"));
        mvc.perform(as(put(ADMIN + "/deliveries/" + ref + "/schedule"), owner)
                .content("{\"confirmedDate\":\"" + date + "\"}")).andExpect(jsonPath("$.code").value("ORDER_CLOSED"));
        mvc.perform(as(post(ADMIN + "/deliveries/" + ref + "/status"), owner).content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- courier cost and Module 7 costing

    @Test
    void courierCostFeedsOrderCostingAndChangesNeedAReason() throws Exception {
        String ref = checkout("del-3-" + n);
        String costing = ADMIN + "/orders/" + ref + "/costing";
        mvc.perform(as(get(costing), owner)).andExpect(jsonPath("$.components[2].component").value("COURIER"))
                .andExpect(jsonPath("$.components[2].status").value("NOT_RECORDED"));
        String d = ADMIN + "/deliveries/" + ref;
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"450.00\"}"))
                .andExpect(jsonPath("$.code").value("COURIER_REQUIRED"));
        long courier = courier("Trans " + n);
        mvc.perform(as(put(d + "/courier"), owner).content("{\"courierId\":%d}".formatted(courier)))
                .andExpect(status().isOk());
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"-1\"}"))
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"450.005\"}"))
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"450\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courierCost").value("450.00"));
        mvc.perform(as(get(costing), owner)).andExpect(jsonPath("$.components[2].status").value("ACTUAL"))
                .andExpect(jsonPath("$.components[2].actual").value("450.00"))
                .andExpect(jsonPath("$.components[2].source").value(containsString(ref)));
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"500.00\"}"))
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"500.00\",\"reason\":\"Invoice\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(get(costing), owner)).andExpect(jsonPath("$.components[2].actual").value("500.00"));
        // the order profit report uses the same costing
        mvc.perform(as(get(ADMIN + "/reports/order-profit"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[?(@.orderReference == '" + ref + "')].componentStatus.COURIER")
                        .value("ACTUAL"))
                .andExpect(jsonPath("$.reconciliation.reconciled").value(true));
    }

    // ---------------------------------------------------------------- secure tracking

    @Test
    void trackingNeedsVerificationAndReturnsOnlyCustomerSafeData() throws Exception {
        String ref = checkout("del-4-" + n);
        String d = ADMIN + "/deliveries/" + ref;
        long courier = courier("Kapruka " + n);
        mvc.perform(as(put(d + "/courier"), owner).content(
                "{\"courierId\":%d,\"trackingReference\":\"KP-1\"}".formatted(courier))).andExpect(status().isOk());
        for (String s : new String[] {"PREPARING", "READY_FOR_DISPATCH"}) {
            mvc.perform(as(patch(ADMIN + "/orders/" + ref + "/status"), owner).content("{\"status\":\"" + s + "\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(as(post(d + "/status"), owner).content("""
                {"status":"HANDED_TO_COURIER","customerMessage":"Parcel handed to the courier.",
                 "internalNote":"SECRET-NOTE-%s"}""".formatted(n))).andExpect(status().isOk());
        mvc.perform(as(put(d + "/courier-cost"), owner).content("{\"amount\":\"777.00\"}")).andExpect(status().isOk());

        // knowing the reference is not enough; unknown references give the same answer
        mvc.perform(get("/api/v1/tracking/" + ref)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRACKING_VERIFICATION_REQUIRED"));
        mvc.perform(get("/api/v1/tracking/APG-2099-99999")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRACKING_VERIFICATION_REQUIRED"));
        mvc.perform(as(get("/api/v1/tracking/" + ref), other)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/tracking/" + ref).header("X-Tracking-Token", "made-up")).andExpect(status().isForbidden());
        // the signed-in owner of the order can open it
        mvc.perform(as(get("/api/v1/tracking/" + ref), customer)).andExpect(status().isOk());

        // wrong phone: same answer, no code is sent, and no code can ever work
        outbox.lastMessageTo("+94770000001");
        String wrong = body(lookup(ref, "077 000 0001").andExpect(status().isAccepted()));
        String right = body(lookup(ref, "0771234567").andExpect(status().isAccepted()));
        assertThat(JsonPath.<String>read(wrong, "$.message")).isEqualTo(JsonPath.read(right, "$.message"));
        assertThat(outbox.lastMessageTo("+94770000001")).isEmpty();
        String code = code(ref);
        mvc.perform(post("/api/v1/tracking/verify/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(confirm(JsonPath.read(wrong, "$.verificationId"), code)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VERIFICATION_CODE_INVALID"));

        String access = body(mvc.perform(post("/api/v1/tracking/verify/confirm")
                .contentType(MediaType.APPLICATION_JSON).content(confirm(JsonPath.read(right, "$.verificationId"),
                        code))).andExpect(status().isOk()));
        String token = JsonPath.read(access, "$.trackingToken");
        // a code works once
        mvc.perform(post("/api/v1/tracking/verify/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(confirm(JsonPath.read(right, "$.verificationId"), code)))
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
        String view = body(mvc.perform(get("/api/v1/tracking/" + ref).header("X-Tracking-Token", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("DISPATCHED"))
                .andExpect(jsonPath("$.deliveryStatus").value("HANDED_TO_COURIER"))
                .andExpect(jsonPath("$.courier.name").value("Kapruka " + n))
                .andExpect(jsonPath("$.courier.trackingReference").value("KP-1"))
                .andExpect(jsonPath("$.latestUpdate").value("Parcel handed to the courier."))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING")));
        assertThat(view).doesNotContain("12 Sample Lane", "SECRET-NOTE", "777", "+94", "Amaya", "amaya@");
        // the token is scoped to its order
        String ref2 = checkout("del-4b-" + n);
        mvc.perform(get("/api/v1/tracking/" + ref2).header("X-Tracking-Token", token))
                .andExpect(status().isForbidden());
        // and expires
        em.flush();
        jdbc.update("update tracking_tokens set expires_at = now() - interval '1 minute' where order_reference = ?",
                ref);
        em.clear();
        mvc.perform(get("/api/v1/tracking/" + ref).header("X-Tracking-Token", token)).andExpect(status().isForbidden());
    }

    @Test
    void trackingCodesExpireLockAfterWrongAttemptsAndLookupsAreRateLimited() throws Exception {
        String ref = checkout("del-5-" + n);
        String first = body(lookup(ref, "0771234567").andExpect(status().isAccepted()));
        String code = code(ref);
        em.flush();
        jdbc.update("update tracking_verifications set expires_at = now() - interval '1 second' where id = ?",
                UUID.fromString(JsonPath.read(first, "$.verificationId")));
        em.clear();
        mvc.perform(post("/api/v1/tracking/verify/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(confirm(JsonPath.read(first, "$.verificationId"), code)))
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));

        String second = body(lookup(ref, "+94 77 123 4567").andExpect(status().isAccepted()));
        String good = code(ref);
        String bad = good.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 4; i++) {
            mvc.perform(post("/api/v1/tracking/verify/confirm").contentType(MediaType.APPLICATION_JSON)
                    .content(confirm(JsonPath.read(second, "$.verificationId"), bad)))
                    .andExpect(jsonPath("$.code").value("VERIFICATION_CODE_INVALID"));
        }
        mvc.perform(post("/api/v1/tracking/verify/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(confirm(JsonPath.read(second, "$.verificationId"), bad)))
                .andExpect(status().isTooManyRequests());
        // locked: even the right code no longer works
        mvc.perform(post("/api/v1/tracking/verify/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(confirm(JsonPath.read(second, "$.verificationId"), good)))
                .andExpect(status().isTooManyRequests());
        // at most 5 lookups per reference and hour
        for (int i = 0; i < 3; i++) {
            lookup(ref, "0771234567").andExpect(status().isAccepted());
        }
        lookup(ref, "0771234567").andExpect(status().isTooManyRequests());
    }

    // ---------------------------------------------------------------- reports and exports

    @Test
    void reportsReconcileWithFinanceFilterByDateAndAreOwnerOnly() throws Exception {
        String a = checkout("rep-1-" + n);
        String b = checkout("rep-2-" + n);
        mvc.perform(as(post(ADMIN + "/orders/" + b + "/cancel"), owner).content("{\"reason\":\"Changed mind\"}"))
                .andExpect(status().isOk());
        String sales = body(mvc.perform(as(get(ADMIN + "/reports/sales").param("from", today.toString())
                .param("to", today.toString()), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliation.reconciled").value(true)));
        long confirmed = num(sales, "$.confirmedOrders");
        assertThat(num(sales, "$.cancelledOrders")).isGreaterThanOrEqualTo(1);
        assertThat(confirmed).isGreaterThanOrEqualTo(1);
        assertThat(JsonPath.<Object>read(sales, "$.byCategory[*].key").toString()).contains("Teddy Bears");
        mvc.perform(as(get(ADMIN + "/reports/financial").param("from", today.toString())
                .param("to", today.toString()), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.figures[0].key").value("SALES"))
                .andExpect(jsonPath("$.figures[0].amount").value(JsonPath.<String>read(sales, "$.sales")))
                .andExpect(jsonPath("$.figures[5].label").value("Estimated order profit"));
        // a future range has no orders
        mvc.perform(as(get(ADMIN + "/reports/sales").param("from", today.plusDays(1).toString())
                .param("to", today.plusDays(2).toString()), owner))
                .andExpect(jsonPath("$.confirmedOrders").value(0)).andExpect(jsonPath("$.sales").value("0.00"));
        mvc.perform(as(get(ADMIN + "/reports/sales").param("from", today.toString())
                .param("to", today.minusDays(1).toString()), owner))
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        mvc.perform(as(get(ADMIN + "/reports/sales").param("from", today.minusDays(400).toString()), owner))
                .andExpect(jsonPath("$.code").value("DATE_RANGE_TOO_LONG"));
        mvc.perform(as(get(ADMIN + "/reports/inventory"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.movements").isArray());
        assertThat(a).isNotEqualTo(b);
        for (String path : new String[] {"/reports/sales", "/reports/inventory", "/reports/financial",
                "/reports/order-profit", "/exports/orders", "/exports"}) {
            mvc.perform(as(get(ADMIN + path), customer)).andExpect(status().isForbidden());
            mvc.perform(get(ADMIN + path)).andExpect(status().isUnauthorized());
        }
        // the dashboard now shows deliveries from Module 8
        mvc.perform(as(get(ADMIN + "/dashboard"), owner)).andExpect(jsonPath("$.deliveries.status").value("AVAILABLE"));
    }

    @Test
    void csvExportsAreOwnerOnlyAuditedAndSafeAgainstFormulaInjection() throws Exception {
        String ref = checkout("csv-1-" + n);
        long courier = courier("=HYPERLINK(\"http://x\") " + n);
        mvc.perform(as(put(ADMIN + "/deliveries/" + ref + "/courier"), owner).content(
                "{\"courierId\":%d,\"trackingReference\":\"@SUM(1+1)\"}".formatted(courier))).andExpect(status().isOk());
        byte[] csv = mvc.perform(as(get(ADMIN + "/exports/deliveries").param("from", today.toString())
                .param("to", today.plusDays(30).toString()), owner)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andReturn().getResponse().getContentAsByteArray();
        String text = new String(csv, StandardCharsets.UTF_8);
        assertThat(text).contains(ref).contains("\"'=HYPERLINK(\"\"http://x\"\") " + n + "\"")
                .contains("\"'@SUM(1+1)\"").doesNotContain(",\"=HYPERLINK").doesNotContain(",\"@SUM");
        String orders = mvc.perform(as(get(ADMIN + "/exports/orders"), owner)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(orders).contains(ref).doesNotContain("12 Sample Lane").doesNotContain("771234567");
        for (String t : new String[] {"sales", "inventory", "financial", "order-profit"}) {
            mvc.perform(as(get(ADMIN + "/exports/" + t), owner)).andExpect(status().isOk());
        }
        mvc.perform(as(get(ADMIN + "/exports/customers"), owner)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from audit_events where action = 'DATA_EXPORTED'",
                Long.class)).isGreaterThanOrEqualTo(6);
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions lookup(String ref, String phone) throws Exception {
        return mvc.perform(post("/api/v1/tracking/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderReference\":\"%s\",\"phone\":\"%s\"}".formatted(ref.toLowerCase(), phone)));
    }

    private String code(String ref) {
        String sms = outbox.lastMessageTo(ORDER_PHONE).orElseThrow();
        assertThat(sms).contains(ref);
        Matcher m = Pattern.compile("(\\d{6})").matcher(sms);
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private static String confirm(String id, String code) {
        return "{\"verificationId\":\"%s\",\"code\":\"%s\"}".formatted(id, code);
    }

    private long courier(String name) throws Exception {
        return num(body(mvc.perform(as(post(ADMIN + "/couriers"), owner).content(
                "{\"name\":\"%s\",\"contactPhone\":\"0112345678\"}".formatted(name.replace("\"", "\\\""))))
                .andExpect(status().isCreated())), "$.id");
    }

    private String checkout(String key) throws Exception {
        mvc.perform(as(post("/api/v1/cart/items"), customer).content("{\"variantId\":%d,\"quantity\":2}"
                .formatted(bear))).andExpect(status().isOk());
        long revision = num(body(mvc.perform(as(get("/api/v1/cart/checkout-draft"), customer))
                .andExpect(status().isOk())), "$.cartRevision");
        String json = """
                {"cartRevision":%d,
                 "customer":{"fullName":"Amaya Silva","phone":"+94 77 123 4567","email":"amaya@example.com"},
                 "recipient":{"sameAsCustomer":false,"name":"Nimali","phone":"+94 77 765 4321","giftMessage":null},
                 "delivery":{"address":{"addressLine1":"12 Sample Lane","city":"Maho","district":"%s"},
                             "areaId":%d,"date":"%s","instructions":null},
                 "paymentMethod":"COD","expectedStandardSubtotal":"4400.00","acceptPolicies":true}
                """.formatted(revision, district, areaId, date);
        return JsonPath.read(body(mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", key)
                .content(json)).andExpect(status().isCreated())), "$.standardOrder.reference");
    }

    private Account account(UserRole role) throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + "@m8b.apgift.local";
        String phone = "+9472" + "%07d".formatted(Long.parseLong(suffix));
        User user = users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Account(user.getId(), JsonPath.read(body, "$.accessToken"));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, Account a) {
        return b.header("X-Requested-With", "XMLHttpRequest").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + a.token());
    }

    private static String body(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    private static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    @SuppressWarnings("unused")
    private static org.hamcrest.Matcher<String> lacks(String s) {
        return not(containsString(s));
    }
}
