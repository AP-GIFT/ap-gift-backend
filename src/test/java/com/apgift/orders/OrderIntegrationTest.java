package com.apgift.orders;

import static com.apgift.orders.OrderTestSupport.Account;
import static com.apgift.orders.OrderTestSupport.PNG;
import static com.apgift.orders.OrderTestSupport.addToCart;
import static com.apgift.orders.OrderTestSupport.area;
import static com.apgift.orders.OrderTestSupport.as;
import static com.apgift.orders.OrderTestSupport.body;
import static com.apgift.orders.OrderTestSupport.cartRevision;
import static com.apgift.orders.OrderTestSupport.checkoutJson;
import static com.apgift.orders.OrderTestSupport.earliestDate;
import static com.apgift.orders.OrderTestSupport.num;
import static com.apgift.orders.OrderTestSupport.savedAddressCheckoutJson;
import static com.apgift.orders.OrderTestSupport.townArea;
import static com.apgift.orders.OrderTestSupport.product;
import static com.apgift.orders.OrderTestSupport.stock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.common.exception.ApiException;
import com.apgift.inventory.api.InventoryQueryService;
import com.apgift.orders.api.OrderContracts.AcceptedQuotation;
import com.apgift.orders.api.OrderContracts.DeliveryEvent;
import com.apgift.orders.api.OrderLifecycleService;
import com.apgift.orders.api.OrderQueryService;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Module 4 end-to-end tests across Modules 1, 2, 3, 6, 7 and 8 on an isolated local database (rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = OrderTestSupport.LOCAL_ONLY)
class OrderIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        OrderTestSupport.register(registry);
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
    private InventoryQueryService stockQuery;
    @Autowired
    private OrderLifecycleService lifecycle;
    @Autowired
    private OrderQueryService orderQuery;
    @Autowired
    private JdbcTemplate jdbc;

    private Account owner;
    private Account customer;
    private Account other;
    private long bear;
    private long bunny;
    private long mug;
    private long areaId;
    private String district;
    private String date;

    @BeforeEach
    void setUp() throws Exception {
        owner = OrderTestSupport.account(mvc, users, encoder, UserRole.OWNER);
        customer = OrderTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        other = OrderTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String n = Long.toString(System.nanoTime());
        bear = product(mvc, owner, category, "Order Bear " + n, "FIXED_PRICE", "STOCKED",
                "[{\"color\":\"Pink\",\"price\":\"2200.00\"}]", "[]")[0];
        bunny = product(mvc, owner, category, "Order Bunny " + n, "FIXED_PRICE", "STOCKED",
                "[{\"color\":\"White\",\"price\":\"950.00\"}]", "[]")[0];
        mug = product(mvc, owner, category, "Printed Mug " + n, "FIXED_PRICE", "MADE_TO_ORDER",
                "[{\"color\":\"White\",\"price\":\"1200.00\"}]",
                "[{\"key\":\"name\",\"label\":\"Name to print\",\"type\":\"TEXT\",\"required\":true,\"maxLength\":20}]")[0];
        stock(mvc, owner, bear, 5);
        stock(mvc, owner, bunny, 5);
        district = "M4District" + n.substring(n.length() - 6);
        areaId = area(mvc, owner, district, "300.00");
        date = earliestDate(mvc, areaId, bear, bunny, mug);
    }

    private String checkout(Account who, String key, String json) throws Exception {
        return body(mvc.perform(as(post("/api/v1/orders"), who).header("Idempotency-Key", key).content(json)));
    }

    private String standardCheckout(String key) throws Exception {
        addToCart(mvc, customer, bear, 2, null);
        String json = checkoutJson(cartRevision(mvc, customer), district, areaId, date, "COD", "4400.00");
        return body(mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", key).content(json))
                .andExpect(status().isCreated()));
    }

    @Test
    void standardCheckoutConfirmsReservesStockCreatesPaymentObligationAndClearsCart() throws Exception {
        String result = standardCheckout("key-standard-0001");
        String ref = JsonPath.read(result, "$.standardOrder.reference");
        assertThat(ref).matches("APG-\\d{4}-\\d{5}");
        assertThat((Object) JsonPath.read(result, "$.customRequest")).isNull();
        assertThat((String) JsonPath.read(result, "$.standardOrder.status")).isEqualTo("CONFIRMED");
        assertThat((String) JsonPath.read(result, "$.standardOrder.itemsSubtotal")).isEqualTo("4400.00");
        assertThat((String) JsonPath.read(result, "$.standardOrder.deliveryCharge")).isEqualTo("300.00");
        assertThat((String) JsonPath.read(result, "$.standardOrder.total")).isEqualTo("4700.00");
        assertThat((String) JsonPath.read(result, "$.standardOrder.delivery.dateKind")).isEqualTo("CONFIRMED");
        assertThat((String) JsonPath.read(result, "$.standardOrder.payment.status")).isEqualTo("PENDING");
        assertThat((String) JsonPath.read(result, "$.standardOrder.payment.amountDue")).isEqualTo("4700.00");
        assertThat((String) JsonPath.read(result, "$.standardOrder.recipient.name")).isEqualTo("Nimali");
        // stock reserved through Module 6
        var s = stockQuery.stockOf(List.of(bear)).get(bear);
        assertThat(s.reserved()).isEqualTo(2);
        assertThat(s.available()).isEqualTo(3);
        // cart items removed after success
        mvc.perform(as(get("/api/v1/cart"), customer)).andExpect(jsonPath("$.itemCount").value(0));
        // My Orders and details
        mvc.perform(as(get("/api/v1/me/orders"), customer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].reference").value(ref))
                .andExpect(jsonPath("$.content[0].paymentStatus").value("PENDING"));
        mvc.perform(as(get("/api/v1/me/orders/" + ref), customer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unitPrice").value("2200.00"))
                .andExpect(jsonPath("$.progress[0].current").value(true))
                .andExpect(jsonPath("$.timeline.length()").value(1));
        // order-linked payment route (Module 7 service, Module 4 lookup)
        mvc.perform(as(get("/api/v1/orders/" + ref + "/payment"), customer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.amountDue").value("4700.00"));
    }

    @Test
    void repeatedCheckoutWithSameKeyReturnsSameOrderWithoutDuplicates() throws Exception {
        addToCart(mvc, customer, bear, 1, null);
        String json = checkoutJson(cartRevision(mvc, customer), district, areaId, date, "COD", null);
        String first = body(mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-replay-01")
                .content(json)).andExpect(status().isCreated()));
        String second = body(mvc.perform(as(post("/api/v1/orders"), customer)
                .header("Idempotency-Key", "key-replay-01").content(json)).andExpect(status().isOk()));
        assertThat((String) JsonPath.read(second, "$.standardOrder.reference"))
                .isEqualTo(JsonPath.read(first, "$.standardOrder.reference"));
        assertThat((Boolean) JsonPath.read(second, "$.replayed")).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from orders where customer_id = ?", Long.class,
                customer.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where customer_id = ?", Long.class,
                customer.id())).isEqualTo(1);
        assertThat(stockQuery.stockOf(List.of(bear)).get(bear).reserved()).isEqualTo(1);
        // same key, different request
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-replay-01")
                        .content(json.replace("Nimali", "Kasun")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        // no key
        mvc.perform(as(post("/api/v1/orders"), customer).content(json)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void mixedCartCreatesConfirmedStandardOrderAndSeparateCustomRequestWithoutStockOrPayment() throws Exception {
        addToCart(mvc, customer, bunny, 1, null);
        addToCart(mvc, customer, mug, 1, "{\"name\":\"Amaya\"}");
        String result = checkout(customer, "key-mixed-0001",
                checkoutJson(cartRevision(mvc, customer), district, areaId, date, "COD", "950.00"));
        String std = JsonPath.read(result, "$.standardOrder.reference");
        String custom = JsonPath.read(result, "$.customRequest.reference");
        assertThat(std).isNotEqualTo(custom);
        assertThat((String) JsonPath.read(result, "$.standardOrder.checkoutId"))
                .isEqualTo(JsonPath.read(result, "$.customRequest.checkoutId"));
        assertThat((String) JsonPath.read(result, "$.customRequest.status")).isEqualTo("SUBMITTED");
        assertThat((Object) JsonPath.read(result, "$.customRequest.total")).isNull();
        assertThat((String) JsonPath.read(result, "$.customRequest.knownItemsSubtotal")).isEqualTo("1200.00");
        assertThat((String) JsonPath.read(result, "$.customRequest.payment.status")).isEqualTo("NOT_DUE");
        assertThat((String) JsonPath.read(result, "$.customRequest.delivery.dateKind")).isEqualTo("REQUESTED");
        assertThat((Boolean) JsonPath.read(result, "$.customRequest.designApprovalRequired")).isTrue();
        assertThat((String) JsonPath.read(result, "$.customRequest.designs[0].status")).isNotBlank();
        assertThat((String) JsonPath.read(result, "$.customRequest.items[0].customization[0].value"))
                .isEqualTo("Amaya");
        // custom requests reserve nothing and owe nothing
        assertThat(jdbc.queryForObject("select count(*) from inventory_reservations where reference_id = ?",
                Long.class, custom)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, custom)).isZero();
        mvc.perform(as(get("/api/v1/me/orders?type=CUSTOM"), customer))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].quotationRequired").value(true));
    }

    @Test
    void validationFailuresKeepTheCartAndCreateNothing() throws Exception {
        addToCart(mvc, customer, bear, 1, null);
        long rev = cartRevision(mvc, customer);
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-card-0001")
                        .content(checkoutJson(rev, district, areaId, date, "CARD", null)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PAYMENT_METHOD_NOT_SUPPORTED"));
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-date-0001")
                        .content(checkoutJson(rev, district, areaId, LocalDate.now().minusDays(1).toString(), "COD",
                                null)))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-area-0001")
                        .content(checkoutJson(rev, "OtherDistrict", areaId, date, "COD", null)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DELIVERY_DESTINATION_NOT_ELIGIBLE"));
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-rev-00001")
                        .content(checkoutJson(rev + 5, district, areaId, date, "COD", null)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CART_CHANGED"));
        mvc.perform(as(get("/api/v1/cart"), customer)).andExpect(jsonPath("$.itemCount").value(1));
        assertThat(jdbc.queryForObject("select count(*) from orders where customer_id = ?", Long.class,
                customer.id())).isZero();
        // login is mandatory
        mvc.perform(post("/api/v1/orders").header("X-Requested-With", "XMLHttpRequest")
                        .contentType("application/json").content(checkoutJson(rev, district, areaId, date, "COD", null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void deliveryAreaIsResolvedFromTheAddressPreferringTheTownArea() throws Exception {
        long townAreaId = townArea(mvc, owner, district, "Maho Town", "150.00");
        addToCart(mvc, customer, bear, 1, null);
        long rev = cartRevision(mvc, customer);
        // the town-specific area wins over the district-wide one, whatever the client sent
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-town-mismatch")
                        .content(checkoutJson(rev, "Maho Town", district, areaId, date)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DELIVERY_AREA_ADDRESS_MISMATCH"));
        // availability resolves the same area from district + town (case and spacing do not matter)
        mvc.perform(get("/api/v1/delivery/availability").param("district", district.toLowerCase())
                        .param("town", "  maho   town ").param("variantId", Long.toString(bear)))
                .andExpect(jsonPath("$.destination.eligible").value(true))
                .andExpect(jsonPath("$.destination.area.id").value(townAreaId))
                .andExpect(jsonPath("$.destination.deliveryCharge").value("150.00"));
        String result = checkout(customer, "key-town-0000001", checkoutJson(rev, "Maho Town", district, null, date));
        assertThat((String) JsonPath.read(result, "$.standardOrder.deliveryCharge")).isEqualTo("150.00");
        assertThat(jdbc.queryForObject("select delivery_area_id from orders where reference = ?", Long.class,
                (String) JsonPath.read(result, "$.standardOrder.reference"))).isEqualTo(townAreaId);
        // any other town of the district falls back to the district-wide area
        addToCart(mvc, customer, bear, 1, null);
        String other = checkout(customer, "key-town-0000002",
                checkoutJson(cartRevision(mvc, customer), "Somewhere Else", district, areaId, date));
        assertThat((String) JsonPath.read(other, "$.standardOrder.deliveryCharge")).isEqualTo("300.00");
    }

    @Test
    void townOnlyDistrictsAndInactiveAreasAreNotDeliverable() throws Exception {
        String n = Long.toString(System.nanoTime());
        String townOnly = "M4TownOnly" + n.substring(n.length() - 6);
        long kandyArea = townArea(mvc, owner, townOnly, "Peradeniya", "400.00");
        addToCart(mvc, customer, bear, 1, null);
        long rev = cartRevision(mvc, customer);
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-townonly-001")
                        .content(checkoutJson(rev, "Katugastota", townOnly, kandyArea, date)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DELIVERY_DESTINATION_NOT_ELIGIBLE"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Katugastota")));
        jdbc.update("update delivery_areas set active = false where id = ?", kandyArea);
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-townonly-002")
                        .content(checkoutJson(rev, "Peradeniya", townOnly, null, date)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DELIVERY_DESTINATION_NOT_ELIGIBLE"));
        assertThat(jdbc.queryForObject("select count(*) from orders where customer_id = ?", Long.class,
                customer.id())).isZero();
    }

    @Test
    void savedAddressesAreValidatedAgainstTheirResolvedArea() throws Exception {
        long elsewhere = num(body(mvc.perform(as(post("/api/v1/me/addresses"), customer).content("""
                {"label":"Office","recipientName":"Amaya Silva","recipientPhone":"0771234567",
                 "addressLine1":"5 Lake Road","city":"Nowhere","district":"NoAreaDistrict"}
                """)).andExpect(status().isCreated())), "$.id");
        long home = num(body(mvc.perform(as(post("/api/v1/me/addresses"), customer).content("""
                {"label":"Home","recipientName":"Amaya Silva","recipientPhone":"0771234567",
                 "addressLine1":"7 Hill Street","city":"Maho","district":"%s"}
                """.formatted(district))).andExpect(status().isCreated())), "$.id");
        addToCart(mvc, customer, bear, 1, null);
        long rev = cartRevision(mvc, customer);
        // a saved address outside every area cannot borrow another area's charge
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-saved-000001")
                        .content(savedAddressCheckoutJson(rev, elsewhere, areaId, date)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DELIVERY_DESTINATION_NOT_ELIGIBLE"));
        String result = checkout(customer, "key-saved-000002", savedAddressCheckoutJson(rev, home, null, date));
        assertThat((String) JsonPath.read(result, "$.standardOrder.deliveryCharge")).isEqualTo("300.00");
    }

    @Test
    void historicalPricesStayWhenCatalogPricesChange() throws Exception {
        addToCart(mvc, customer, bear, 1, null);
        long rev = cartRevision(mvc, customer);
        // stale expected subtotal is refused instead of charging a different amount
        mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", "key-price-001")
                        .content(checkoutJson(rev, district, areaId, date, "COD", "2000.00")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_CHANGED"));
        String ref = JsonPath.read(checkout(customer, "key-price-002",
                checkoutJson(rev, district, areaId, date, "COD", "2200.00")), "$.standardOrder.reference");
        jdbc.update("update product_variants set price = 9999.00 where id = ?", bear);
        mvc.perform(as(get("/api/v1/me/orders/" + ref), customer))
                .andExpect(jsonPath("$.items[0].unitPrice").value("2200.00"))
                .andExpect(jsonPath("$.total").value("2500.00"));
        assertThat(orderQuery.requireByReference(ref).total()).isEqualByComparingTo("2500.00");
    }

    @Test
    void customersSeeOnlyTheirOwnOrdersAndNoOwnerData() throws Exception {
        String ref = JsonPath.read(standardCheckout("key-owner-0001"), "$.standardOrder.reference");
        mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/notes"), owner)
                .content("{\"note\":\"Secret packing note\"}")).andExpect(status().isCreated());
        mvc.perform(as(get("/api/v1/me/orders/" + ref), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/orders/" + ref + "/payment"), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/orders/" + ref + "/payment-proofs"), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/me/orders"), other)).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(as(get("/api/v1/admin/orders"), customer)).andExpect(status().isForbidden());
        mvc.perform(as(patch("/api/v1/admin/orders/" + ref + "/status"), customer)
                .content("{\"status\":\"PREPARING\"}")).andExpect(status().isForbidden());
        String own = body(mvc.perform(as(get("/api/v1/me/orders/" + ref), customer)).andExpect(status().isOk()));
        assertThat(own).doesNotContain("Secret packing note").doesNotContain("customerId")
                .doesNotContain("reserved from available stock");
        mvc.perform(as(post("/api/v1/orders"), owner).header("Idempotency-Key", "key-owner-0002")
                        .content(checkoutJson(1, district, areaId, date, "COD", null)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CUSTOMER_ONLY"));
    }

    @Test
    void ownerMovesStandardOrderThroughLifecycleAndStockIsIssuedOnDispatch() throws Exception {
        String ref = JsonPath.read(standardCheckout("key-life-00001"), "$.standardOrder.reference");
        String base = "/api/v1/admin/orders/" + ref;
        mvc.perform(as(get("/api/v1/admin/orders?status=CONFIRMED&type=STANDARD&q=" + ref), owner))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].customerName").value("Amaya Silva"));
        mvc.perform(as(get("/api/v1/admin/orders?paymentStatus=PENDING&q=" + ref), owner))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(as(get("/api/v1/admin/orders?paymentStatus=PAID&q=" + ref), owner))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(as(get("/api/v1/admin/orders?deliveryDate=" + date + "&q=" + ref), owner))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(as(get(base), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.owner.allowedTransitions[0]").value("PREPARING"))
                .andExpect(jsonPath("$.owner.stockReserved").value(true))
                .andExpect(jsonPath("$.owner.reservations[0].quantity").value(2))
                .andExpect(jsonPath("$.owner.canCancel").value(true));
        // skipping a stage is refused
        mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"DISPATCHED\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("TRANSITION_NOT_ALLOWED"));
        for (String s : List.of("PREPARING", "READY_FOR_DISPATCH", "DISPATCHED")) {
            mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"" + s + "\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value(s));
        }
        var s = stockQuery.stockOf(List.of(bear)).get(bear);
        assertThat(s.onHand()).isEqualTo(3);
        assertThat(s.reserved()).isZero();
        mvc.perform(as(post(base + "/cancel"), owner).content("{\"reason\":\"Too late\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_CANCELLABLE"));
        // Module 8 delivery event completes the order; repeat is ignored
        lifecycle.recordDeliveryEvent(ref, DeliveryEvent.DELIVERED, null);
        lifecycle.recordDeliveryEvent(ref, DeliveryEvent.DELIVERED, null);
        mvc.perform(as(get(base), owner)).andExpect(jsonPath("$.order.status").value("COMPLETED"))
                .andExpect(jsonPath("$.order.timeline.length()").value(6))
                .andExpect(jsonPath("$.owner.allowedTransitions.length()").value(0));
        assertThat(stockQuery.stockOf(List.of(bear)).get(bear).onHand()).isEqualTo(3);
    }

    @Test
    void cancellationReleasesStockAndCancelsPaymentObligation() throws Exception {
        String ref = JsonPath.read(standardCheckout("key-cancel-001"), "$.standardOrder.reference");
        String version = JsonPath.read(body(mvc.perform(as(get("/api/v1/admin/orders/" + ref), owner))),
                "$.owner.version").toString();
        mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/cancel"), owner)
                        .content("{\"reason\":\"Customer called to cancel\",\"version\":" + (Long.parseLong(version) + 7)
                                + "}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_DATA"));
        mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/cancel"), owner)
                        .content("{\"reason\":\"Customer called to cancel\",\"version\":" + version + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("CANCELLED"))
                .andExpect(jsonPath("$.order.payment.status").value("CANCELLED"))
                .andExpect(jsonPath("$.owner.canCancel").value(false));
        var s = stockQuery.stockOf(List.of(bear)).get(bear);
        assertThat(s.reserved()).isZero();
        assertThat(s.available()).isEqualTo(5);
        mvc.perform(as(patch("/api/v1/admin/orders/" + ref + "/status"), owner).content("{\"status\":\"PREPARING\"}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void customRequestNeedsReviewQuotationAcceptanceAndApprovedDesign() throws Exception {
        addToCart(mvc, customer, mug, 2, "{\"name\":\"Amaya\"}");
        String result = checkout(customer, "key-custom-001",
                checkoutJson(cartRevision(mvc, customer), district, areaId, date, "COD", null));
        String ref = JsonPath.read(result, "$.customRequest.reference");
        String base = "/api/v1/admin/orders/" + ref;
        // owner cannot confirm or set quotation statuses directly
        mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"CONFIRMED\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUOTATION_FLOW_REQUIRED"));
        mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"UNDER_REVIEW\"}"))
                .andExpect(status().isOk());
        // Module 5 contract: quotation sent and accepted
        lifecycle.markQuotationSent(ref, "Q-TEST-1");
        assertThatThrownBy(() -> lifecycle.confirmAcceptedQuotation(new AcceptedQuotation(ref,
                new BigDecimal("3000.555"), LocalDate.parse(date), "Q-TEST-1", 0)))
                .isInstanceOf(ApiException.class).hasMessageContaining("2 decimal");
        lifecycle.confirmAcceptedQuotation(new AcceptedQuotation(ref, new BigDecimal("2700.00"),
                LocalDate.parse(date), "Q-TEST-1", 0));
        lifecycle.confirmAcceptedQuotation(new AcceptedQuotation(ref, new BigDecimal("2700.00"),
                LocalDate.parse(date), "Q-TEST-1", 0)); // idempotent
        mvc.perform(as(get("/api/v1/me/orders/" + ref), customer)).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.total").value("2700.00"))
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.amountDue").value("2700.00"))
                .andExpect(jsonPath("$.delivery.dateKind").value("CONFIRMED"));
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, ref)).isEqualTo(1);
        mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"PREPARING\"}"))
                .andExpect(status().isOk());
        // design approval gate (Module 3)
        mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"READY_FOR_DISPATCH\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DESIGN_APPROVAL_PENDING"));
        String designId = JsonPath.read(body(mvc.perform(as(get(base), owner))), "$.order.designs[0].designId");
        mvc.perform(multipart("/api/v1/admin/designs/" + designId + "/versions")
                        .file(new MockMultipartFile("file", "proof.png", "image/png", PNG)).param("note", "Proof 1")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(as(post("/api/v1/me/designs/" + designId + "/versions/1/approve"), customer).content("{}"))
                .andExpect(status().isOk());
        mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"READY_FOR_DISPATCH\"}"))
                .andExpect(status().isOk());
        // customer collects: COMPLETED from READY_FOR_DISPATCH
        mvc.perform(as(patch(base + "/status"), owner).content("{\"status\":\"COMPLETED\",\"note\":\"Collected\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("COMPLETED"));
    }

    @Test
    void ownerDeclinesCustomRequestWithReasonAndDesignIsClosed() throws Exception {
        addToCart(mvc, customer, mug, 1, "{\"name\":\"Amaya\"}");
        String ref = JsonPath.read(checkout(customer, "key-decline-01",
                checkoutJson(cartRevision(mvc, customer), district, areaId, date, "COD", null)),
                "$.customRequest.reference");
        mvc.perform(as(patch("/api/v1/admin/orders/" + ref + "/status"), owner).content("{\"status\":\"DECLINED\"}"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        mvc.perform(as(patch("/api/v1/admin/orders/" + ref + "/status"), owner)
                        .content("{\"status\":\"DECLINED\",\"note\":\"We cannot print this design.\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("DECLINED"))
                .andExpect(jsonPath("$.order.designs[0].status").value("CANCELLED"));
        assertThat(Set.of("DECLINED")).contains(orderQuery.requireByReference(ref).status());
    }
}
