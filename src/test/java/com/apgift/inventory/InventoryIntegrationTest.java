package com.apgift.inventory;

import static com.apgift.inventory.InventoryTestSupport.bearer;
import static com.apgift.inventory.InventoryTestSupport.body;
import static com.apgift.inventory.InventoryTestSupport.id;
import static com.apgift.inventory.InventoryTestSupport.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.common.exception.ApiException;
import com.apgift.inventory.api.InventoryCostService;
import com.apgift.inventory.api.InventoryQueryService;
import com.apgift.inventory.api.InventoryReservationService;
import com.apgift.inventory.api.InventoryReservationService.StockLine;
import com.apgift.inventory.api.InventoryReservationService.StockUnavailableException;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** Module 6 end-to-end tests on an isolated local PostgreSQL database (each test is rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = InventoryTestSupport.LOCAL_ONLY)
class InventoryIntegrationTest {

    private static final String API = "/api/v1/admin";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        InventoryTestSupport.register(registry);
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
    private InventoryReservationService reservations;
    @Autowired
    private InventoryQueryService query;
    @Autowired
    private InventoryCostService costs;

    private String owner;
    private long productId;
    private long pink;
    private long cream;
    private String productSlug;

    @BeforeEach
    void setUp() throws Exception {
        owner = InventoryTestSupport.token(mockMvc, users, encoder, UserRole.OWNER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String name = "Inventory Bear " + System.nanoTime();
        ResultActions created = mockMvc.perform(bearer(post(API + "/products"), owner).content(product(category, name,
                "STOCKED", "[{\"size\":\"3.5 Feet\",\"color\":\"Pink\",\"price\":\"4400.00\"},"
                        + "{\"size\":\"3.5 Feet\",\"color\":\"Cream\",\"price\":\"4400.00\"}]")))
                .andExpect(status().isCreated());
        productId = id(created, "$.id");
        pink = id(created, "$.variants[0].id");
        cream = id(created, "$.variants[1].id");
        productSlug = JsonPath.read(body(created), "$.slug");
        mockMvc.perform(bearer(patch(API + "/products/" + productId + "/status"), owner)
                .content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());
    }

    private ResultActions adjust(long variantId, int change, String reason, String extra) throws Exception {
        return mockMvc.perform(bearer(post(API + "/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":%d,\"reason\":\"%s\"%s}".formatted(variantId, change, reason,
                        extra)));
    }

    private ResultActions variant(long variantId) throws Exception {
        return mockMvc.perform(bearer(get(API + "/inventory/variants/" + variantId), owner));
    }

    private long supplier(String name) throws Exception {
        return id(mockMvc.perform(bearer(post(API + "/suppliers"), owner).content(
                "{\"name\":\"%s\",\"contactPerson\":\"Contact A\",\"phone\":\"+94 77 000 0000\",\"supplierType\":\"Teddy bear wholesaler\"}"
                        .formatted(name))).andExpect(status().isCreated()), "$.id");
    }

    private ResultActions createPurchase(long supplierId, String items) throws Exception {
        return mockMvc.perform(bearer(post(API + "/purchases"), owner).content(
                "{\"supplierId\":%d,\"purchaseDate\":\"2026-12-01\",\"items\":%s}".formatted(supplierId, items)));
    }

    private ResultActions receive(long purchaseId, String key, String lines) throws Exception {
        return mockMvc.perform(bearer(post(API + "/purchases/" + purchaseId + "/receipts"), owner)
                .header("Idempotency-Key", key).content("{\"lines\":" + lines + "}"));
    }

    @Test
    void untouchedStockedVariantIsOutOfStockEverywhere() throws Exception {
        variant(pink).andExpect(status().isOk()).andExpect(jsonPath("$.onHandQuantity").value(0))
                .andExpect(jsonPath("$.stockStatus").value("OUT_OF_STOCK"));
        mockMvc.perform(get("/api/v1/products/" + productSlug)).andExpect(status().isOk())
                .andExpect(jsonPath("$.availability").value("OUT_OF_STOCK"));
    }

    @Test
    void adjustmentsCalculateAvailableStockAndKeepHistory() throws Exception {
        adjust(pink, 15, "OPENING_STOCK", ",\"unitCost\":\"1000.00\"").andExpect(status().isCreated())
                .andExpect(jsonPath("$.onHandQuantity").value(15)).andExpect(jsonPath("$.availableQuantity").value(15))
                .andExpect(jsonPath("$.averageUnitCost").value("1000.00"))
                .andExpect(jsonPath("$.stockStatus").value("IN_STOCK"));
        reservations.reserve("ORDER", "APG-T-1", List.of(new StockLine(pink, 4)));
        variant(pink).andExpect(jsonPath("$.reservedQuantity").value(4)).andExpect(jsonPath("$.availableQuantity").value(11));

        // Reserved units are protected: only 11 can be adjusted away.
        adjust(pink, -12, "DAMAGED", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ADJUSTMENT_BELOW_RESERVED"));
        adjust(pink, -2, "OPENING_STOCK", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_ADJUSTMENT_REASON"));
        adjust(pink, 0, "COUNT_CORRECTION", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_ADJUSTMENT"));
        adjust(pink, -1, "OTHER", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ADJUSTMENT_NOTE_REQUIRED"));
        adjust(pink, -3, "DAMAGED", ",\"reference\":\"DMG-1\",\"note\":\"Torn seam\"").andExpect(status().isCreated())
                .andExpect(jsonPath("$.onHandQuantity").value(12)).andExpect(jsonPath("$.reservedQuantity").value(4))
                .andExpect(jsonPath("$.availableQuantity").value(8));

        mockMvc.perform(bearer(get(API + "/inventory/variants/" + pink + "/movements"), owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].type").value("ADJUSTMENT_OUT"))
                .andExpect(jsonPath("$.content[0].reason").value("DAMAGED"))
                .andExpect(jsonPath("$.content[0].onHandAfter").value(12))
                .andExpect(jsonPath("$.content[1].type").value("RESERVATION"))
                .andExpect(jsonPath("$.content[2].type").value("ADJUSTMENT_IN"));
    }

    @Test
    void thresholdsDriveLowStockStatusAndCatalogAvailability() throws Exception {
        adjust(pink, 5, "OPENING_STOCK", "").andExpect(status().isCreated());
        mockMvc.perform(bearer(patch(API + "/inventory/variants/" + pink + "/settings"), owner)
                .content("{\"lowStockThreshold\":5}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockStatus").value("LOW_STOCK"));
        mockMvc.perform(bearer(patch(API + "/inventory/variants/" + pink + "/settings"), owner)
                .content("{\"lowStockThreshold\":-1}")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/" + productSlug)).andExpect(status().isOk())
                .andExpect(jsonPath("$.variants[0].availability").value("LOW_STOCK"))
                .andExpect(jsonPath("$.variants[0].availableQuantity").doesNotExist());
        mockMvc.perform(bearer(get(API + "/inventory?status=LOW_STOCK&q=" + "Inventory Bear"), owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[?(@.variantId == " + pink + ")]").exists());
        mockMvc.perform(bearer(get(API + "/dashboard"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.inventory.status").value("AVAILABLE"));
    }

    @Test
    void purchaseDoesNotChangeStockAndPartialReceivingWorks() throws Exception {
        adjust(pink, 10, "OPENING_STOCK", ",\"unitCost\":\"1000.00\"").andExpect(status().isCreated());
        long supplierId = supplier("Plush Wholesale " + System.nanoTime());
        ResultActions created = createPurchase(supplierId, "[{\"variantId\":%d,\"quantity\":8,\"unitCost\":\"1300.00\"},"
                .formatted(pink) + "{\"variantId\":%d,\"quantity\":2,\"unitCost\":\"1250.50\"}]".formatted(cream))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.reference").value(org.hamcrest.Matchers
                        .matchesPattern("AP-P-\\d{4}-\\d{4,}")))
                .andExpect(jsonPath("$.totalCost").value("12901.00"))
                .andExpect(jsonPath("$.receivingStatus").value("PENDING_RECEIPT"))
                // Module 7 Part B provides the supplier payment figures
                .andExpect(jsonPath("$.payment.status").value("NOT_PAID"))
                .andExpect(jsonPath("$.payment.outstandingAmount").value("12901.00"))
                .andExpect(jsonPath("$.financeConnected").value(true));
        long purchaseId = id(created, "$.id");
        long pinkItem = id(created, "$.items[0].id");
        long creamItem = id(created, "$.items[1].id");
        variant(pink).andExpect(jsonPath("$.onHandQuantity").value(10));

        // Partial: 6 accepted, 1 damaged, 1 missing of the pink line.
        receive(purchaseId, "rcpt-1", "[{\"purchaseItemId\":%d,\"acceptedQuantity\":6,\"damagedQuantity\":1,\"missingQuantity\":1}]"
                .formatted(pinkItem)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.receivingStatus").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.items[0].remainingQuantity").value(0))
                .andExpect(jsonPath("$.damagedUnits").value(1)).andExpect(jsonPath("$.missingUnits").value(1));
        // Weighted average: (10 x 1000 + 6 x 1300) / 16 = 1112.50
        variant(pink).andExpect(jsonPath("$.onHandQuantity").value(16))
                .andExpect(jsonPath("$.averageUnitCost").value("1112.50"));

        // Duplicate receipt key is rejected and changes nothing.
        receive(purchaseId, "rcpt-1", "[{\"purchaseItemId\":%d,\"acceptedQuantity\":1,\"damagedQuantity\":0,\"missingQuantity\":0}]"
                .formatted(creamItem)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RECEIPT"));
        // More than expected is rejected.
        receive(purchaseId, "rcpt-2", "[{\"purchaseItemId\":%d,\"acceptedQuantity\":3,\"damagedQuantity\":0,\"missingQuantity\":0}]"
                .formatted(creamItem)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RECEIPT_EXCEEDS_REMAINING"));
        receive(purchaseId, "rcpt-3", "[{\"purchaseItemId\":%d,\"acceptedQuantity\":2,\"damagedQuantity\":0,\"missingQuantity\":0}]"
                .formatted(creamItem)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.receivingStatus").value("RECEIVED"))
                .andExpect(jsonPath("$.receipts.length()").value(2));
        variant(cream).andExpect(jsonPath("$.onHandQuantity").value(2))
                .andExpect(jsonPath("$.averageUnitCost").value("1250.50"));
        receive(purchaseId, "rcpt-4", "[{\"purchaseItemId\":%d,\"acceptedQuantity\":1,\"damagedQuantity\":0,\"missingQuantity\":0}]"
                .formatted(creamItem)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PURCHASE_ALREADY_RECEIVED"));

        // Received purchases are locked and cannot be cancelled.
        mockMvc.perform(bearer(post(API + "/purchases/" + purchaseId + "/cancel"), owner)
                .content("{\"version\":99}")).andExpect(status().isConflict());
        assertThat(costs.purchaseCost(purchaseId).orElseThrow().totalCost()).isEqualByComparingTo("12901.00");
        mockMvc.perform(bearer(get(API + "/suppliers/" + supplierId), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.purchaseCount").value(1)).andExpect(jsonPath("$.totalPurchases").value("12901.00"))
                .andExpect(jsonPath("$.outstandingBalance").value("12901.00"));
    }

    @Test
    void purchaseEditingAndCancellationRules() throws Exception {
        long supplierId = supplier("Gift Supply " + System.nanoTime());
        ResultActions created = createPurchase(supplierId,
                "[{\"variantId\":%d,\"quantity\":4,\"unitCost\":\"500\"}]".formatted(pink)).andExpect(status().isCreated());
        long purchaseId = id(created, "$.id");
        long version = id(created, "$.version");
        createPurchase(supplierId, "[{\"variantId\":%d,\"quantity\":1,\"unitCost\":\"5\"},{\"variantId\":%d,\"quantity\":1,\"unitCost\":\"5\"}]"
                .formatted(pink, pink)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PURCHASE_ITEM"));
        createPurchase(supplierId, "[]").andExpect(status().isBadRequest());

        ResultActions updated = mockMvc.perform(bearer(put(API + "/purchases/" + purchaseId), owner).content(
                "{\"supplierId\":%d,\"purchaseDate\":\"2026-12-02\",\"version\":%d,\"items\":[{\"variantId\":%d,\"quantity\":6,\"unitCost\":\"500\"},{\"variantId\":%d,\"quantity\":1,\"unitCost\":\"450\"}]}"
                        .formatted(supplierId, version, pink, cream))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCost").value("3450.00")).andExpect(jsonPath("$.items.length()").value(2));
        long newVersion = id(updated, "$.version");
        mockMvc.perform(bearer(put(API + "/purchases/" + purchaseId), owner).content(
                "{\"supplierId\":%d,\"purchaseDate\":\"2026-12-02\",\"version\":%d,\"items\":[{\"variantId\":%d,\"quantity\":6,\"unitCost\":\"500\"}]}"
                        .formatted(supplierId, version, pink))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_DATA"));
        variant(pink).andExpect(jsonPath("$.onHandQuantity").value(0));

        mockMvc.perform(bearer(post(API + "/purchases/" + purchaseId + "/cancel"), owner)
                .content("{\"reason\":\"Supplier out of stock\",\"version\":%d}".formatted(newVersion)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.receivingStatus").value("CANCELLED"));
        receive(purchaseId, "after-cancel", "[{\"purchaseItemId\":1,\"acceptedQuantity\":1,\"damagedQuantity\":0,\"missingQuantity\":0}]")
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("PURCHASE_CANCELLED"));
        mockMvc.perform(bearer(get(API + "/purchases/summary"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.financeConnected").value(true))
                .andExpect(jsonPath("$.outstandingSupplierPayments").isString());
    }

    @Test
    void reservationIsAllOrNothingAndCancellationReleases() throws Exception {
        adjust(pink, 3, "OPENING_STOCK", "").andExpect(status().isCreated());
        adjust(cream, 1, "OPENING_STOCK", "").andExpect(status().isCreated());

        assertThatThrownBy(() -> reservations.reserve("ORDER", "APG-T-2",
                List.of(new StockLine(pink, 2), new StockLine(cream, 2))))
                .isInstanceOf(StockUnavailableException.class)
                .satisfies(ex -> assertThat(((StockUnavailableException) ex).shortages()).hasSize(1));
        assertThat(query.stockOf(List.of(pink)).get(pink).reserved()).isZero();

        var result = reservations.reserve("ORDER", "APG-T-3", List.of(new StockLine(pink, 1), new StockLine(pink, 1),
                new StockLine(cream, 1)));
        assertThat(result.alreadyReserved()).isFalse();
        // Repeating the same confirmation is idempotent and does not double-reserve.
        assertThat(reservations.reserve("ORDER", "APG-T-3", List.of(new StockLine(pink, 2), new StockLine(cream, 1)))
                .alreadyReserved()).isTrue();
        assertThat(query.stockOf(List.of(pink)).get(pink).available()).isEqualTo(1);
        assertThat(query.stockOf(List.of(cream)).get(cream).status().name()).isEqualTo("OUT_OF_STOCK");

        assertThat(reservations.release("ORDER", "APG-T-3", "Order cancelled")).isEqualTo(2);
        assertThat(reservations.release("ORDER", "APG-T-3", "Order cancelled")).isZero();
        assertThat(query.stockOf(List.of(pink)).get(pink).reserved()).isZero();
        assertThat(query.stockOf(List.of(pink)).get(pink).onHand()).isEqualTo(3);
        assertThatThrownBy(() -> reservations.issue("ORDER", "APG-T-3")).isInstanceOf(ApiException.class)
                .hasMessageContaining("released");
    }

    @Test
    void stockIssueHappensExactlyOnceWithCostSnapshot() throws Exception {
        adjust(pink, 5, "OPENING_STOCK", ",\"unitCost\":\"800.00\"").andExpect(status().isCreated());
        reservations.reserve("ORDER", "APG-T-4", List.of(new StockLine(pink, 2)));

        var first = reservations.issue("ORDER", "APG-T-4");
        assertThat(first.alreadyIssued()).isFalse();
        assertThat(first.issued().get(0).unitCost()).isEqualByComparingTo("800.00");
        var second = reservations.issue("ORDER", "APG-T-4");
        assertThat(second.alreadyIssued()).isTrue();

        var stock = query.stockOf(List.of(pink)).get(pink);
        assertThat(stock.onHand()).isEqualTo(3);
        assertThat(stock.reserved()).isZero();
        assertThat(reservations.release("ORDER", "APG-T-4", "late cancel")).isZero();
        assertThat(costs.issuedCosts("ORDER", "APG-T-4")).singleElement()
                .satisfies(c -> assertThat(c.totalCost()).isEqualByComparingTo(new BigDecimal("1600.00")));
        assertThatThrownBy(() -> reservations.issue("ORDER", "APG-UNKNOWN")).isInstanceOf(ApiException.class);
    }

    @Test
    void suppliersAreManagedAndProtected() throws Exception {
        String name = "Chocolate Trade " + System.nanoTime();
        long supplierId = supplier(name);
        mockMvc.perform(bearer(post(API + "/suppliers"), owner).content("{\"name\":\"" + name.toUpperCase() + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUPPLIER_NAME_EXISTS"));
        mockMvc.perform(bearer(post(API + "/suppliers"), owner).content("{\"name\":\"X\",\"email\":\"nope\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(bearer(put(API + "/suppliers/" + supplierId), owner)
                .content("{\"name\":\"%s\",\"active\":false,\"version\":0}".formatted(name)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        createPurchase(supplierId, "[{\"variantId\":%d,\"quantity\":1,\"unitCost\":\"10\"}]".formatted(pink))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("SUPPLIER_INACTIVE"));
        mockMvc.perform(bearer(get(API + "/suppliers?active=false&q=" + "Chocolate Trade"), owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].name").value(name));
        mockMvc.perform(bearer(get(API + "/suppliers/types"), owner)).andExpect(status().isOk());

        String customer = InventoryTestSupport.token(mockMvc, users, encoder, UserRole.CUSTOMER);
        mockMvc.perform(bearer(get(API + "/inventory"), customer)).andExpect(status().isForbidden());
        mockMvc.perform(get(API + "/suppliers")).andExpect(status().isUnauthorized());
    }

    @Test
    void madeToOrderProductsAreNotStocked() throws Exception {
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        ResultActions created = mockMvc.perform(bearer(post(API + "/products"), owner).content(product(category,
                "Made Bear " + System.nanoTime(), "MADE_TO_ORDER", "[{\"size\":\"Small\",\"price\":\"900\"}]")))
                .andExpect(status().isCreated());
        long variantId = id(created, "$.variants[0].id");
        adjust(variantId, 2, "OPENING_STOCK", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VARIANT_NOT_STOCKED"));
        var result = reservations.reserve("ORDER", "APG-T-5", List.of(new StockLine(variantId, 1)));
        assertThat(result.lines().get(0).tracked()).isFalse();
    }
}
