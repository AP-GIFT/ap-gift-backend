package com.apgift.inventory;

import static com.apgift.inventory.InventoryTestSupport.bearer;
import static com.apgift.inventory.InventoryTestSupport.id;
import static com.apgift.inventory.InventoryTestSupport.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.inventory.api.InventoryQueryService;
import com.apgift.inventory.api.InventoryReservationService;
import com.apgift.inventory.api.InventoryReservationService.StockLine;
import com.apgift.inventory.api.InventoryReservationService.StockUnavailableException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Real concurrent transactions (no test rollback) on the isolated local test database. Data created here is
 * removed in {@link #cleanUp()}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = InventoryTestSupport.LOCAL_ONLY)
class InventoryConcurrencyIntegrationTest {

    private static final String API = "/api/v1/admin";
    private static final int THREADS = 8;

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
    private JdbcTemplate jdbc;

    private String owner;
    private long productId;
    private long variantId;
    private Long supplierId;

    @BeforeEach
    void setUp() throws Exception {
        owner = InventoryTestSupport.token(mockMvc, users, encoder, UserRole.OWNER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        ResultActions created = mockMvc.perform(bearer(post(API + "/products"), owner).content(product(category,
                "Concurrency Bear " + System.nanoTime(), "STOCKED", "[{\"size\":\"Standard\",\"price\":\"1500\"}]")))
                .andExpect(status().isCreated());
        productId = id(created, "$.id");
        variantId = id(created, "$.variants[0].id");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from stock_receipt_items where variant_id = ?", variantId);
        jdbc.update("delete from stock_receipts where purchase_id in (select purchase_id from purchase_items where variant_id = ?)", variantId);
        List<Long> purchaseIds = jdbc.queryForList("select purchase_id from purchase_items where variant_id = ?",
                Long.class, variantId);
        jdbc.update("delete from purchase_items where variant_id = ?", variantId);
        purchaseIds.forEach(id -> jdbc.update("delete from purchases where id = ?", id));
        if (supplierId != null) {
            jdbc.update("delete from suppliers where id = ?", supplierId);
        }
        jdbc.update("delete from stock_movements where variant_id = ?", variantId);
        jdbc.update("delete from inventory_reservations where variant_id = ?", variantId);
        jdbc.update("delete from inventory_balances where variant_id = ?", variantId);
        jdbc.update("delete from product_variants where product_id = ?", productId);
        jdbc.update("delete from product_occasions where product_id = ?", productId);
        jdbc.update("delete from products where id = ?", productId);
        // The single-owner rule allows one owner; remove the committed test owner so other tests can create theirs.
        jdbc.update("delete from auth_sessions where user_id in (select id from users where email like '%@inv.apgift.local')");
        jdbc.update("delete from users where email like '%@inv.apgift.local'");
    }

    private <T> List<Future<T>> race(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            for (Future<T> f : futures) {
                try {
                    f.get(60, TimeUnit.SECONDS);
                } catch (java.util.concurrent.ExecutionException ignored) {
                    // inspected by the caller
                }
            }
            return futures;
        } finally {
            pool.shutdownNow();
        }
    }

    private static int succeeded(List<? extends Future<?>> futures) {
        int ok = 0;
        for (Future<?> f : futures) {
            try {
                f.get();
                ok++;
            } catch (Exception ignored) {
                // failed attempt
            }
        }
        return ok;
    }

    @Test
    void concurrentReservationsNeverOversell() throws Exception {
        mockMvc.perform(bearer(post(API + "/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":5,\"reason\":\"OPENING_STOCK\"}".formatted(variantId)))
                .andExpect(status().isCreated());
        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            String ref = "APG-C-" + variantId + "-" + i;
            tasks.add(() -> reservations.reserve("ORDER", ref, List.of(new StockLine(variantId, 1))));
        }
        List<Future<Object>> results = race(tasks);
        assertThat(succeeded(results)).isEqualTo(5);
        for (Future<Object> f : results) {
            try {
                f.get();
            } catch (java.util.concurrent.ExecutionException ex) {
                assertThat(ex.getCause()).isInstanceOf(StockUnavailableException.class);
            }
        }
        var stock = query.stockOf(List.of(variantId)).get(variantId);
        assertThat(stock.reserved()).isEqualTo(5);
        assertThat(stock.available()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from inventory_reservations where variant_id = ?", Long.class,
                variantId)).isEqualTo(5);
    }

    @Test
    void concurrentIssueOfTheSameOrderHappensOnce() throws Exception {
        mockMvc.perform(bearer(post(API + "/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":4,\"reason\":\"OPENING_STOCK\"}".formatted(variantId)))
                .andExpect(status().isCreated());
        String ref = "APG-I-" + variantId;
        reservations.reserve("ORDER", ref, List.of(new StockLine(variantId, 3)));
        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> reservations.issue("ORDER", ref));
        }
        List<Future<Object>> results = race(tasks);
        assertThat(succeeded(results)).isEqualTo(THREADS);
        long fresh = results.stream().filter(f -> {
            try {
                return !((InventoryReservationService.IssueResult) f.get()).alreadyIssued();
            } catch (Exception ex) {
                return false;
            }
        }).count();
        assertThat(fresh).isEqualTo(1);
        var stock = query.stockOf(List.of(variantId)).get(variantId);
        assertThat(stock.onHand()).isEqualTo(1);
        assertThat(stock.reserved()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from stock_movements where variant_id = ? and movement_type = 'ISSUE'",
                Long.class, variantId)).isEqualTo(1);
    }

    @Test
    void concurrentDuplicateReceiptsAddStockOnce() throws Exception {
        supplierId = id(mockMvc.perform(bearer(post(API + "/suppliers"), owner)
                .content("{\"name\":\"Race Supplier %d\"}".formatted(System.nanoTime()))).andExpect(status().isCreated()),
                "$.id");
        ResultActions purchase = mockMvc.perform(bearer(post(API + "/purchases"), owner).content(
                "{\"supplierId\":%d,\"purchaseDate\":\"2026-12-01\",\"items\":[{\"variantId\":%d,\"quantity\":10,\"unitCost\":\"700\"}]}"
                        .formatted(supplierId, variantId))).andExpect(status().isCreated());
        long purchaseId = id(purchase, "$.id");
        long itemId = id(purchase, "$.items[0].id");
        String body = "{\"lines\":[{\"purchaseItemId\":%d,\"acceptedQuantity\":4,\"damagedQuantity\":0,\"missingQuantity\":0}]}"
                .formatted(itemId);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> mockMvc.perform(bearer(post(API + "/purchases/" + purchaseId + "/receipts"), owner)
                    .header("Idempotency-Key", "same-delivery").content(body)).andReturn().getResponse().getStatus());
        }
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : race(tasks)) {
            statuses.add(f.get());
        }
        assertThat(statuses).containsOnlyOnce(201);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(THREADS - 1);
        assertThat(query.stockOf(List.of(variantId)).get(variantId).onHand()).isEqualTo(4);
    }
}
