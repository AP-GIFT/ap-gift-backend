package com.apgift.quotations;

import static com.apgift.quotations.QuotationTestSupport.Account;
import static com.apgift.quotations.QuotationTestSupport.area;
import static com.apgift.quotations.QuotationTestSupport.as;
import static com.apgift.quotations.QuotationTestSupport.body;
import static com.apgift.quotations.QuotationTestSupport.customRequest;
import static com.apgift.quotations.QuotationTestSupport.earliestDate;
import static com.apgift.quotations.QuotationTestSupport.num;
import static com.apgift.quotations.QuotationTestSupport.product;
import static com.apgift.quotations.QuotationTestSupport.stock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.inventory.api.InventoryQueryService;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Module 5 quotation flows across Modules 3, 4, 6, 7 and 8 on an isolated local database (rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = QuotationTestSupport.LOCAL_ONLY)
class QuotationIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        QuotationTestSupport.register(registry);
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
    private JdbcTemplate jdbc;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private Account owner;
    private Account customer;
    private Account other;
    private long bear;
    private long mug;
    private long areaId;
    private String district;
    private String date;
    private String ref;

    @BeforeEach
    void setUp() throws Exception {
        owner = QuotationTestSupport.account(mvc, users, encoder, UserRole.OWNER);
        customer = QuotationTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        other = QuotationTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String n = Long.toString(System.nanoTime());
        bear = product(mvc, owner, category, "Quote Bear " + n, "FIXED_PRICE", "STOCKED",
                "[{\"color\":\"Pink\",\"price\":\"2200.00\"}]", "[]")[0];
        mug = product(mvc, owner, category, "Quote Mug " + n, "FIXED_PRICE", "MADE_TO_ORDER",
                "[{\"color\":\"White\",\"price\":\"1200.00\"}]",
                "[{\"key\":\"name\",\"label\":\"Name to print\",\"type\":\"TEXT\",\"required\":true,\"maxLength\":20}]")[0];
        stock(mvc, owner, bear, 5, "OPENING_STOCK");
        district = "M5District" + n.substring(n.length() - 6);
        areaId = area(mvc, owner, district, "300.00");
        date = earliestDate(mvc, areaId, bear, mug);
        ref = customRequest(mvc, customer, mug, 2, district, areaId, date, "key-m5-" + n);
    }

    private String createDraft() throws Exception {
        return body(mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/quotations"), owner))
                .andExpect(status().isCreated()));
    }

    private String draftJson(int bearQty, String mugPrice, String proposedDate, String message) {
        return """
                {"items":[
                   {"sourceItemReference":"%s/1","quantity":2,"unitPrice":"%s"},
                   {"variantId":%d,"quantity":%d,"unitPrice":"2200.00","note":"Added teddy as proposed"}],
                 "charges":[{"type":"PACKAGING","amount":"350.00"},{"type":"CUSTOMIZATION","amount":"200.00"},
                            {"type":"DELIVERY","amount":"300.00"}],
                 "proposedDeliveryDate":"%s","extraPreparationDays":0,"ownerMessage":"%s"}
                """.formatted(ref, mugPrice, bear, bearQty, proposedDate, message);
    }

    private long draftAndSend(int bearQty, String mugPrice) throws Exception {
        long id = num(createDraft(), "$.id");
        mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), owner)
                .content(draftJson(bearQty, mugPrice, date, "Please review"))).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), owner).content("{}"))
                .andExpect(status().isOk());
        return id;
    }

    private org.springframework.test.web.servlet.ResultActions decide(Account who, long id, String decision,
            int version, String message) throws Exception {
        return mvc.perform(as(post("/api/v1/quotations/" + id + "/decision"), who).content(
                "{\"decision\":\"%s\",\"versionNumber\":%d,\"message\":%s}".formatted(decision, version,
                        message == null ? "null" : "\"" + message + "\"")));
    }

    /** Runs a statement inside a savepoint and returns the database error (the test transaction stays usable). */
    private String databaseRefuses(String sql, Object... args) {
        jdbc.execute("savepoint m5_check");
        try {
            jdbc.update(sql, args);
            return "no error";
        } catch (RuntimeException e) {
            jdbc.execute("rollback to savepoint m5_check");
            return e.getMessage();
        }
    }

    private String orderStatus() throws Exception {
        return JsonPath.read(body(mvc.perform(as(get("/api/v1/admin/orders/" + ref), owner))), "$.order.status");
    }

    @Test
    void ownerDraftsVersionOneFromTheRequestWithCompleteBreakdownAndSendsItWithoutConfirming() throws Exception {
        String draft = createDraft();
        assertThat(orderStatus()).isEqualTo("UNDER_REVIEW");
        assertThat((Integer) JsonPath.read(draft, "$.versionNumber")).isEqualTo(1);
        assertThat((String) JsonPath.read(draft, "$.status")).isEqualTo("DRAFT");
        assertThat((String) JsonPath.read(draft, "$.items[0].sourceItemReference")).isEqualTo(ref + "/1");
        assertThat((Integer) JsonPath.read(draft, "$.items[0].requestedQuantity")).isEqualTo(2);
        assertThat((String) JsonPath.read(draft, "$.deliveryCharge")).isEqualTo("300.00");
        // one draft at a time
        mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/quotations"), owner))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_DRAFT_EXISTS"));
        long id = num(draft, "$.id");
        String updated = body(mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), owner)
                .content(draftJson(1, "1250.00", date, "Please review"))).andExpect(status().isOk()));
        assertThat((String) JsonPath.read(updated, "$.itemsSubtotal")).isEqualTo("4700.00");
        assertThat((String) JsonPath.read(updated, "$.chargesTotal")).isEqualTo("850.00");
        assertThat((String) JsonPath.read(updated, "$.total")).isEqualTo("5550.00");
        assertThat((Boolean) JsonPath.read(updated, "$.items[1].substitution")).isTrue();
        assertThat((Boolean) JsonPath.read(updated, "$.items[0].substitution")).isFalse();
        assertThat(((Number) JsonPath.read(updated, "$.items[0].variantId")).longValue()).isEqualTo(mug);
        assertThat((Integer) JsonPath.read(updated, "$.items[1].availability.available")).isEqualTo(5);
        mvc.perform(as(get("/api/v1/admin/quotations/" + id + "/validation"), owner))
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.deliveryOk").value(true));
        // the customer never sees drafts
        mvc.perform(as(get("/api/v1/orders/" + ref + "/quotations"), customer))
                .andExpect(jsonPath("$.versions.length()").value(0)).andExpect(jsonPath("$.current").isEmpty());
        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), owner).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SENT"))
                .andExpect(jsonPath("$.validUntil").isNotEmpty());
        assertThat(orderStatus()).isEqualTo("AWAITING_CUSTOMER_ACCEPTANCE");
        // sending does not confirm: no stock reserved, no payment obligation
        assertThat(stockQuery.stockOf(List.of(bear)).get(bear).reserved()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, ref)).isZero();
        String mine = body(mvc.perform(as(get("/api/v1/orders/" + ref + "/quotations"), customer))
                .andExpect(status().isOk()));
        assertThat((Integer) JsonPath.read(mine, "$.current.versionNumber")).isEqualTo(1);
        assertThat((Boolean) JsonPath.read(mine, "$.current.canDecide")).isTrue();
        assertThat((Object) JsonPath.read(mine, "$.current.items[1].availability")).isNull();
        assertThat((String) JsonPath.read(mine, "$.current.charges[0].type")).isEqualTo("PACKAGING");
    }

    @Test
    void ownerCanTemporarilyRemoveEveryDraftItemWhileEditing() throws Exception {
        long id = num(createDraft(), "$.id");
        mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), owner)
                .content("""
                        {"items":[],"charges":[{"type":"DELIVERY","amount":"0.00"}]}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), owner).content("{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUOTATION_ITEMS_REQUIRED"));
    }

    @Test
    void revisionsKeepHistoryImmutableAndStaleOrDuplicateAcceptanceIsRejected() throws Exception {
        long v1 = draftAndSend(1, "1200.00");
        // customer asks for changes: back to review, v1 closed
        decide(customer, v1, "CHANGES_REQUESTED", 1, null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CHANGE_DETAILS_REQUIRED"));
        decide(customer, v1, "CHANGES_REQUESTED", 1, "Please use a blue bow").andExpect(status().isOk());
        assertThat(orderStatus()).isEqualTo("UNDER_REVIEW");
        decide(customer, v1, "ACCEPTED", 1, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTATION_ALREADY_DECIDED"));
        // v2 is copied from v1 and sent
        String v2Draft = createDraft();
        long v2 = num(v2Draft, "$.id");
        assertThat((Integer) JsonPath.read(v2Draft, "$.basedOnVersion")).isEqualTo(1);
        assertThat((String) JsonPath.read(v2Draft, "$.total")).isEqualTo("5450.00");
        mvc.perform(as(post("/api/v1/admin/quotations/" + v2 + "/send"), owner)).andExpect(status().isOk());
        // owner revises again before the customer answers: v3 supersedes v2
        long v3 = num(createDraft(), "$.id");
        mvc.perform(as(patch("/api/v1/admin/quotations/" + v3 + "/draft"), owner)
                .content(draftJson(1, "1100.00", date, "Revised price"))).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/admin/quotations/" + v3 + "/send"), owner)).andExpect(status().isOk());
        decide(customer, v2, "ACCEPTED", 2, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTATION_OUTDATED"));
        decide(customer, v3, "ACCEPTED", 2, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTATION_VERSION_MISMATCH"));
        // sent versions are immutable through the API and in the database
        mvc.perform(as(patch("/api/v1/admin/quotations/" + v2 + "/draft"), owner)
                .content(draftJson(1, "900.00", date, "x"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTATION_NOT_DRAFT"));
        assertThat(databaseRefuses("update quotation_items set unit_price = 1 where quotation_id = ?", v1))
                .contains("immutable");
        assertThat(databaseRefuses("update quotations set total = 1 where id = ?", v2)).contains("immutable");
        // accept the current version: order confirmed through Module 4 with stock and payment obligation
        String accepted = body(decide(customer, v3, "ACCEPTED", 3, "Looks lovely").andExpect(status().isOk()));
        assertThat((String) JsonPath.read(accepted, "$.orderStatus")).isEqualTo("CONFIRMED");
        assertThat(orderStatus()).isEqualTo("CONFIRMED");
        mvc.perform(as(get("/api/v1/me/orders/" + ref), customer)).andExpect(jsonPath("$.total").value("5250.00"))
                .andExpect(jsonPath("$.payment.amountDue").value("5250.00"))
                .andExpect(jsonPath("$.delivery.confirmedDate").value(date));
        assertThat(stockQuery.stockOf(List.of(bear)).get(bear).reserved()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, ref)).isEqualTo(1);
        decide(customer, v3, "ACCEPTED", 3, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTATION_ALREADY_DECIDED"));
        String history = body(mvc.perform(as(get("/api/v1/admin/orders/" + ref + "/quotations"), owner)));
        assertThat((List<String>) JsonPath.read(history, "$.quotations[*].status"))
                .containsExactly("ACCEPTED", "SUPERSEDED", "CHANGES_REQUESTED");
        assertThat((Boolean) JsonPath.read(history, "$.canCreateVersion")).isFalse();
        assertThat((String) JsonPath.read(history, "$.quotations[2].decision.message"))
                .isEqualTo("Please use a blue bow");
    }

    @Test
    void onlyTheOrdersCustomerCanSeeOrDecideAndOwnersCannotDecide() throws Exception {
        long id = draftAndSend(1, "1200.00");
        mvc.perform(as(get("/api/v1/orders/" + ref + "/quotations"), other)).andExpect(status().isNotFound());
        decide(other, id, "ACCEPTED", 1, null).andExpect(status().isNotFound());
        decide(owner, id, "ACCEPTED", 1, null).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/admin/orders/" + ref + "/quotations"), customer)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), customer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/orders/" + ref + "/quotations")).andExpect(status().isUnauthorized());
        assertThat(orderStatus()).isEqualTo("AWAITING_CUSTOMER_ACCEPTANCE");
    }

    @Test
    void invalidStockOrDatesBlockSendingAndAcceptanceWithoutPartialChanges() throws Exception {
        long id = num(createDraft(), "$.id");
        mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), owner)
                .content(draftJson(9, "1200.00", date, "x"))).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), owner))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUOTATION_ITEM_UNAVAILABLE"));
        mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), owner)
                .content(draftJson(1, "1200.00", LocalDate.now().minusDays(2).toString(), "x")))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("DELIVERY_DATE_PAST"));
        mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), owner)
                .content(draftJson(1, "1200.00", LocalDate.parse(date).plusDays(500).toString(), "x")))
                .andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/admin/quotations/" + id + "/validation"), owner))
                .andExpect(jsonPath("$.deliveryOk").value(false));
        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), owner))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.startsWith("DELIVERY_DATE_")));
        mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), owner)
                .content(draftJson(2, "1200.00", date, "x"))).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), owner)).andExpect(status().isOk());
        // stock disappears after sending: acceptance is refused and nothing changes
        stock(mvc, owner, bear, -4, "DAMAGED");
        decide(customer, id, "ACCEPTED", 1, null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUOTATION_ITEM_UNAVAILABLE"));
        assertThat(orderStatus()).isEqualTo("AWAITING_CUSTOMER_ACCEPTANCE");
        assertThat(jdbc.queryForObject("select count(*) from quotation_decisions where quotation_id = ?", Long.class,
                id)).isZero();
        assertThat(jdbc.queryForObject("select status from quotations where id = ?", String.class, id))
                .isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, ref)).isZero();
        assertThat(stockQuery.stockOf(List.of(bear)).get(bear).reserved()).isZero();
    }

    @Test
    void expiredQuotationsCannotBeAcceptedAndDeclineClosesTheRequest() throws Exception {
        long id = draftAndSend(1, "1200.00");
        // simulate the passing of the validity date (test-only bypass of the immutability trigger, rolled back)
        jdbc.execute("alter table quotations disable trigger trg_quotations_terms_immutable");
        jdbc.update("update quotations set valid_until = current_date - 1 where id = ?", id);
        jdbc.execute("alter table quotations enable trigger trg_quotations_terms_immutable");
        entityManager.clear();
        mvc.perform(as(get("/api/v1/orders/" + ref + "/quotations"), customer))
                .andExpect(jsonPath("$.current").isEmpty())
                .andExpect(jsonPath("$.versions[0].displayStatus").value("EXPIRED"));
        decide(customer, id, "ACCEPTED", 1, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTATION_EXPIRED"));
        // the owner sends a fresh version; the customer declines it
        long v2 = num(createDraft(), "$.id");
        mvc.perform(as(post("/api/v1/admin/quotations/" + v2 + "/send"), owner)).andExpect(status().isOk());
        decide(customer, v2, "DECLINED", 2, "Too late for the birthday").andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("DECLINED"));
        assertThat(orderStatus()).isEqualTo("DECLINED");
        mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/quotations"), owner))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_NOT_ALLOWED"));
    }
}
