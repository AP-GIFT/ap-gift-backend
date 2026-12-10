package com.apgift.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import com.apgift.common.exception.ApiException;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.api.DeliveryContracts.DateKind;
import com.apgift.delivery.api.DeliveryContracts.DeliveryCheck;
import com.apgift.delivery.api.DeliveryContracts.DeliveryQuote;
import com.apgift.delivery.api.DeliveryValidationService;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Module 8 Part A end-to-end tests on an isolated local PostgreSQL database (each test is rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class DeliveryIntegrationTest {

    private static final String ADMIN = "/api/v1/admin/settings";
    private static final String PASSWORD = "Teddy2026pass";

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
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private DeliveryValidationService delivery;
    @Autowired
    private BusinessTime businessTime;

    private String owner;
    private LocalDate today;
    private long nearArea;
    private long farArea;

    @BeforeEach
    void setUp() throws Exception {
        owner = token(UserRole.OWNER);
        today = businessTime.today();
        nearArea = id(createArea("Nearby test town", "TestDistrictA", "Near Town", "350.00", true, 0)
                .andExpect(status().isCreated()), "$.id");
        farArea = id(createArea("Far test district", "TestDistrictB", null, "800.00", false, 1)
                .andExpect(status().isCreated()), "$.id");
    }

    // Owner settings

    @Test
    void ownerReadsAndUpdatesSettingsWithVersionCheck() throws Exception {
        String body = body(mockMvc.perform(bearer(get(ADMIN + "/delivery"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.minLeadWorkingDays").value(3))
                .andExpect(jsonPath("$.sundaysUnavailable").value(true))
                .andExpect(jsonPath("$.sundayDeliveries").value(false))
                .andExpect(jsonPath("$.publicHolidayDeliveries").value(false))
                .andExpect(jsonPath("$.nearbyOnlyCategorySlugs[0]").value("customized-cakes")));
        int version = JsonPath.read(body, "$.version");
        mockMvc.perform(bearer(patch(ADMIN + "/delivery"), owner)
                        .content("{\"minLeadWorkingDays\":4,\"saturdayDeliveries\":false,\"version\":" + version + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.minLeadWorkingDays").value(4))
                .andExpect(jsonPath("$.saturdayDeliveries").value(false));
        mockMvc.perform(bearer(patch(ADMIN + "/delivery"), owner)
                        .content("{\"minLeadWorkingDays\":5,\"version\":" + version + "}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_DATA"));
        mockMvc.perform(bearer(patch(ADMIN + "/delivery"), owner)
                        .content("{\"minLeadWorkingDays\":0,\"version\":" + (version + 1) + "}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ownerCanTurnSundayAndHolidayDeliveriesOnWhileBlockedDatesStayClosed() throws Exception {
        LocalDate sunday = today.plusDays(14).with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        LocalDate holiday = sunday.plusDays(3); // a Wednesday
        LocalDate blockedSunday = sunday.plusDays(7);
        block(holiday, "PUBLIC_HOLIDAY", "Test Poya Day").andExpect(status().isCreated());
        block(blockedSunday, "SHOP_CLOSURE", "Stock taking").andExpect(status().isCreated());
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, sunday, List.of())),
                "DELIVERY_DATE_SUNDAY");
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, holiday, List.of())),
                "DELIVERY_DATE_PUBLIC_HOLIDAY");

        int version = JsonPath.read(body(mockMvc.perform(bearer(get(ADMIN + "/delivery"), owner))
                .andExpect(status().isOk())), "$.version");
        String updated = body(mockMvc.perform(bearer(patch(ADMIN + "/delivery"), owner)
                        .content("{\"sundayDeliveries\":true,\"publicHolidayDeliveries\":true,\"version\":"
                                + version + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sundayDeliveries").value(true))
                .andExpect(jsonPath("$.publicHolidayDeliveries").value(true))
                .andExpect(jsonPath("$.sundaysUnavailable").value(false))
                .andExpect(jsonPath("$.publicHolidaysUnavailable").value(false))
                .andExpect(jsonPath("$.saturdayDeliveries").value(true)));

        assertThat(delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, sunday, List.of())).date())
                .isEqualTo(sunday);
        assertThat(delivery.validateConfirmedDate(DeliveryCheck.forArea(nearArea, holiday, List.of())).date())
                .isEqualTo(holiday);
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, blockedSunday, List.of())),
                "DELIVERY_DATE_BLOCKED");
        String days = body(availability("from=" + sunday + "&to=" + blockedSunday + "&areaId=" + nearArea)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rules.sundayDeliveries").value(true))
                .andExpect(jsonPath("$.rules.publicHolidayDeliveries").value(true)));
        assertThat(JsonPath.<List<String>>read(days, "$.days[?(@.date == '" + sunday + "')].status"))
                .containsExactly("AVAILABLE");
        assertThat(JsonPath.<List<String>>read(days, "$.days[?(@.date == '" + holiday + "')].status"))
                .containsExactly("AVAILABLE");
        assertThat(JsonPath.<List<String>>read(days, "$.days[?(@.date == '" + blockedSunday + "')].status"))
                .containsExactly("BLOCKED");

        int next = JsonPath.read(updated, "$.version");
        mockMvc.perform(bearer(patch(ADMIN + "/delivery"), owner)
                        .content("{\"sundayDeliveries\":false,\"version\":" + next + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sundayDeliveries").value(false))
                .andExpect(jsonPath("$.publicHolidayDeliveries").value(true));
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, sunday, List.of())),
                "DELIVERY_DATE_SUNDAY");
    }

    @Test
    void alreadyConfirmedDateSurvivesLaterDaySettingChangesButNotBlocking() throws Exception {
        LocalDate sunday = today.plusDays(14).with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        // Sundays are off (default): a kept, already-confirmed Sunday stays valid; a newly chosen Sunday does not.
        assertThat(delivery.validateConfirmedDate(DeliveryCheck.forArea(nearArea, sunday, List.of()), sunday).date())
                .isEqualTo(sunday);
        assertCode(() -> delivery.validateConfirmedDate(DeliveryCheck.forArea(nearArea, sunday, List.of()),
                sunday.minusDays(1)), "DELIVERY_DATE_SUNDAY");
        LocalDate blocked = sunday.plusDays(2);
        block(blocked, "SHOP_CLOSURE", "Stock taking").andExpect(status().isCreated());
        assertCode(() -> delivery.validateConfirmedDate(DeliveryCheck.forArea(nearArea, blocked, List.of()),
                blocked), "DELIVERY_DATE_BLOCKED");
    }

    @Test
    void customersAndGuestsCannotChangeSettings() throws Exception {
        String customer = token(UserRole.CUSTOMER);
        mockMvc.perform(bearer(get(ADMIN + "/delivery"), customer)).andExpect(status().isForbidden());
        mockMvc.perform(post(ADMIN + "/blocked-dates").contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isUnauthorized());
    }

    @Test
    void areasRejectDuplicatesAndKeepConfiguredCharges() throws Exception {
        createArea("Duplicate", "testdistricta", "near town", "100.00", false, 0)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DELIVERY_AREA_EXISTS"));
        createArea("Negative", "TestDistrictC", null, "-1.00", false, 0).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/delivery/areas")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + nearArea + ")].deliveryCharge").value("350.00"));
        // deactivate: no longer offered or accepted
        mockMvc.perform(bearer(put(ADMIN + "/delivery/areas/" + farArea), owner).content(
                        "{\"name\":\"Far test district\",\"district\":\"TestDistrictB\",\"deliveryCharge\":\"800.00\","
                                + "\"cakeDeliveryAllowed\":false,\"active\":false,\"version\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(farArea,
                delivery.earliestDeliveryDate(), List.of())), "DELIVERY_AREA_NOT_ELIGIBLE");
    }

    // Blocked dates and holidays

    @Test
    void blockedDatesAndHolidaysCloseTheCalendar() throws Exception {
        LocalDate first = delivery.earliestDeliveryDate();
        long holiday = id(block(first, "PUBLIC_HOLIDAY", "Test Poya Day").andExpect(status().isCreated()), "$.id");
        block(first, "SHOP_CLOSURE", "Again").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BLOCKED_DATE_EXISTS"));
        block(today.minusDays(1), "SHOP_CLOSURE", "Past").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BLOCKED_DATE_IN_PAST"));

        String body = body(availability("from=" + first + "&to=" + first.plusDays(1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].status").value("PUBLIC_HOLIDAY"))
                .andExpect(jsonPath("$.days[0].reason").value("Test Poya Day"))
                .andExpect(jsonPath("$.holidayCalendarConfigured").value(true)));
        assertThat(LocalDate.parse(JsonPath.read(body, "$.earliestDate"))).isAfter(first);
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, first, List.of())),
                "DELIVERY_DATE_PUBLIC_HOLIDAY");

        mockMvc.perform(bearer(delete(ADMIN + "/blocked-dates/" + holiday), owner)).andExpect(status().isNoContent());
        LocalDate shopClosed = first;
        block(shopClosed, "SHOP_CLOSURE", "Stock taking").andExpect(status().isCreated());
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, shopClosed, List.of())),
                "DELIVERY_DATE_BLOCKED");
        mockMvc.perform(bearer(delete(ADMIN + "/blocked-dates/999999999"), owner)).andExpect(status().isNotFound());
    }

    // Availability and validation

    @Test
    void publicAvailabilityShowsSundaysLeadTimeAndCharge() throws Exception {
        LocalDate sunday = today.plusDays(7).with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        String body = body(availability("areaId=" + nearArea).andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZone").value("Asia/Colombo"))
                .andExpect(jsonPath("$.days[0].status").value("ORDER_DATE"))
                .andExpect(jsonPath("$.requiredWorkingDays").value(3))
                .andExpect(jsonPath("$.destination.eligible").value(true))
                .andExpect(jsonPath("$.destination.deliveryCharge").value("350.00")));
        List<String> sundays = JsonPath.read(body, "$.days[?(@.date == '" + sunday + "')].status");
        assertThat(sundays).containsExactly("SUNDAY");
        LocalDate earliest = LocalDate.parse(JsonPath.read(body, "$.earliestDate"));
        List<Boolean> earliestAvailable = JsonPath.read(body, "$.days[?(@.date == '" + earliest + "')].available");
        assertThat(earliestAvailable).containsExactly(true);
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, sunday, List.of())),
                "DELIVERY_DATE_SUNDAY");
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, today.plusDays(1),
                List.of())), "DELIVERY_DATE_LEAD_TIME");
        availability("from=" + today + "&to=" + today.plusDays(200)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DELIVERY_RANGE_INVALID"));
    }

    @Test
    void productPreparationTimeExtendsTheLeadTime() throws Exception {
        long slowVariant = variant("teddy-bears", "Slow Bear", 7);
        String body = body(availability("variantId=" + slowVariant).andExpect(status().isOk())
                .andExpect(jsonPath("$.requiredWorkingDays").value(7))
                .andExpect(jsonPath("$.preparation[0].preparationDays").value(7)));
        LocalDate earliest = LocalDate.parse(JsonPath.read(body, "$.earliestDate"));
        assertThat(earliest).isAfter(delivery.earliestDeliveryDate());
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, delivery
                .earliestDeliveryDate(), List.of(slowVariant))), "DELIVERY_DATE_LEAD_TIME");
        DeliveryQuote quote = delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, earliest,
                List.of(slowVariant)));
        assertThat(quote.requiredWorkingDays()).isEqualTo(7);
        // area extra lead time adds on top
        assertThat(delivery.earliestDeliveryDate(7)).isEqualTo(earliest);
    }

    @Test
    void invalidDestinationsAreRejected() throws Exception {
        LocalDate date = delivery.earliestDeliveryDate(4);
        assertCode(() -> delivery.validateRequestedDate(new DeliveryCheck(null, "Unknown District", null, date,
                List.of(), List.of(), 0)), "DELIVERY_DESTINATION_NOT_ELIGIBLE");
        assertCode(() -> delivery.validateRequestedDate(new DeliveryCheck(null, null, null, date, List.of(),
                List.of(), 0)), "DELIVERY_AREA_REQUIRED");
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(424242424L, date, List.of())),
                "DELIVERY_AREA_NOT_ELIGIBLE");
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, null, List.of())),
                "DELIVERY_DATE_REQUIRED");
        // address matching: town-specific area first, district-wide area otherwise
        DeliveryQuote byAddress = delivery.validateRequestedDate(new DeliveryCheck(null, "testdistrictb",
                "Any Town", delivery.earliestDeliveryDate(4), List.of(), List.of(), 0));
        assertThat(byAddress.area().id()).isEqualTo(farArea);
        assertThat(byAddress.deliveryCharge()).isEqualByComparingTo(new BigDecimal("800.00"));
        assertThat(byAddress.requiredWorkingDays()).isEqualTo(4); // 3 + area extra 1
        availability("areaId=424242424").andExpect(status().isOk())
                .andExpect(jsonPath("$.destination.eligible").value(false))
                .andExpect(jsonPath("$.destination.code").value("DELIVERY_AREA_NOT_ELIGIBLE"));
    }

    @Test
    void customizedCakesOnlyGoToApprovedNearbyAreas() throws Exception {
        long cake = variant("customized-cakes", "Test Cake", 2);
        LocalDate date = delivery.earliestDeliveryDate(4);
        assertCode(() -> delivery.validateRequestedDate(DeliveryCheck.forArea(farArea, date, List.of(cake))),
                "DELIVERY_AREA_CAKE_RESTRICTED");
        DeliveryQuote ok = delivery.validateRequestedDate(DeliveryCheck.forArea(nearArea, date, List.of(cake)));
        assertThat(ok.nearbyOnlyItems()).isTrue();
        availability("areaId=" + farArea + "&variantId=" + cake).andExpect(status().isOk())
                .andExpect(jsonPath("$.nearbyOnlyItems").value(true))
                .andExpect(jsonPath("$.destination.eligible").value(false))
                .andExpect(jsonPath("$.destination.code").value("DELIVERY_AREA_CAKE_RESTRICTED"));
    }

    @Test
    void confirmedDateSkipsCustomerLeadTimeButNotClosures() {
        LocalDate tomorrow = today.plusDays(1);
        LocalDate workingSoon = tomorrow;
        while (!delivery.isDeliveryDay(workingSoon)) {
            workingSoon = workingSoon.plusDays(1);
        }
        LocalDate soon = workingSoon;
        DeliveryQuote confirmed = delivery.validateConfirmedDate(DeliveryCheck.forArea(nearArea, soon, List.of()));
        assertThat(confirmed.kind()).isEqualTo(DateKind.CONFIRMED);
        LocalDate sunday = today.with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.SUNDAY));
        assertCode(() -> delivery.validateConfirmedDate(DeliveryCheck.forArea(nearArea, sunday, List.of())),
                "DELIVERY_DATE_SUNDAY");
    }

    @Test
    void unknownProductsAreRejected() throws Exception {
        availability("variantId=987654321").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DELIVERY_ITEM_NOT_FOUND"));
    }

    // helpers

    private void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOf(ApiException.class).extracting("code").isEqualTo(code);
    }

    private ResultActions availability(String query) throws Exception {
        return mockMvc.perform(get("/api/v1/delivery/availability?" + query));
    }

    private ResultActions createArea(String name, String district, String town, String charge, boolean cake,
            int extra) throws Exception {
        String townJson = town == null ? "null" : "\"" + town + "\"";
        return mockMvc.perform(bearer(post(ADMIN + "/delivery/areas"), owner).content(
                ("{\"name\":\"%s\",\"district\":\"%s\",\"town\":%s,\"deliveryCharge\":\"%s\","
                        + "\"cakeDeliveryAllowed\":%s,\"extraLeadWorkingDays\":%d}")
                        .formatted(name, district, townJson, charge, cake, extra)));
    }

    private ResultActions block(LocalDate date, String type, String reason) throws Exception {
        return mockMvc.perform(bearer(post(ADMIN + "/blocked-dates"), owner)
                .content("{\"date\":\"%s\",\"type\":\"%s\",\"reason\":\"%s\"}".formatted(date, type, reason)));
    }

    private long variant(String categorySlug, String name, int preparationDays) throws Exception {
        long category = categories.findBySlug(categorySlug).orElseThrow().getId();
        String json = """
                {"categoryId":%d,"name":"%s %d","shortDescription":"Test","description":"Test product.",
                 "pricingMode":"FIXED_PRICE","fulfilmentType":"MADE_TO_ORDER","preparationDays":%d,
                 "giftBoxEligible":false,"featured":false,"occasions":["BIRTHDAY"],
                 "variants":[{"size":"Standard","color":"Pink","price":"1000.00"}],"customizationFields":[]}
                """.formatted(category, name, System.nanoTime(), preparationDays);
        ResultActions created = mockMvc.perform(bearer(post("/api/v1/admin/products"), owner).content(json))
                .andExpect(status().isCreated());
        long productId = id(created, "$.id");
        mockMvc.perform(bearer(patch("/api/v1/admin/products/" + productId + "/status"), owner)
                .content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());
        return id(created, "$.variants[0].id");
    }

    private String token(UserRole role) throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + "@delivery.apgift.local";
        String phone = "+9477" + "%07d".formatted(Long.parseLong(suffix));
        users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON);
    }

    private static long id(ResultActions result, String path) throws Exception {
        Number n = JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
        return n.longValue();
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }
}
