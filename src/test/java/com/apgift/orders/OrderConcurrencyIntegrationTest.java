package com.apgift.orders;

import static com.apgift.orders.OrderTestSupport.Account;
import static com.apgift.orders.OrderTestSupport.addToCart;
import static com.apgift.orders.OrderTestSupport.area;
import static com.apgift.orders.OrderTestSupport.as;
import static com.apgift.orders.OrderTestSupport.cartRevision;
import static com.apgift.orders.OrderTestSupport.checkoutJson;
import static com.apgift.orders.OrderTestSupport.earliestDate;
import static com.apgift.orders.OrderTestSupport.product;
import static com.apgift.orders.OrderTestSupport.stock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.inventory.api.InventoryQueryService;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Real commits (no test transaction): concurrent stock reservation, concurrent idempotent replays and full rollback
 * of a failed checkout. Runs only on a disposable local database; data uses unique names.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = OrderTestSupport.LOCAL_ONLY)
class OrderConcurrencyIntegrationTest {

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
    private JdbcTemplate jdbc;

    @org.junit.jupiter.api.AfterEach
    void removeCommittedOwner() {
        // keep committed test products out of other tests' public catalog searches
        jdbc.update("update products set status = 'ARCHIVED' where name like 'Last Bear %'");
        // the single-owner rule allows one owner; remove this class's committed owner so other tests can create theirs
        jdbc.update("delete from auth_sessions where user_id in (select id from users where role = 'OWNER' and email like '%@m4.apgift.local')");
        jdbc.update("delete from users where role = 'OWNER' and email like '%@m4.apgift.local'");
    }

    private record Fixture(Account owner, long variant, long areaId, String district, String date) {
    }

    private Fixture fixture(int units) throws Exception {
        Account owner = OrderTestSupport.account(mvc, users, encoder, UserRole.OWNER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String n = Long.toString(System.nanoTime());
        long variant = product(mvc, owner, category, "Last Bear " + n, "FIXED_PRICE", "STOCKED",
                "[{\"color\":\"Pink\",\"price\":\"1500.00\"}]", "[]")[0];
        stock(mvc, owner, variant, units);
        String district = "M4C" + n.substring(n.length() - 7);
        long areaId = area(mvc, owner, district, "250.00");
        return new Fixture(owner, variant, areaId, district, earliestDate(mvc, areaId, variant));
    }

    private MockHttpServletResponse place(Account customer, String key, String json) throws Exception {
        return mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", key).content(json))
                .andReturn().getResponse();
    }

    @Test
    void concurrentCheckoutsNeverOversellTheLastUnits() throws Exception {
        Fixture f = fixture(3);
        int buyers = 8;
        List<Account> customers = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            Account c = OrderTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
            addToCart(mvc, c, f.variant(), 1, null);
            customers.add(c);
            bodies.add(checkoutJson(cartRevision(mvc, c), f.district(), f.areaId(), f.date(), "COD", null));
        }
        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> results = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            int idx = i;
            results.add(pool.submit((Callable<MockHttpServletResponse>) () -> {
                start.await();
                return place(customers.get(idx), "key-race-" + idx + "-" + f.variant(), bodies.get(idx));
            }));
        }
        start.countDown();
        int created = 0;
        int refused = 0;
        for (Future<MockHttpServletResponse> r : results) {
            MockHttpServletResponse res = r.get();
            if (res.getStatus() == 201) {
                created++;
            } else {
                assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(422);
                assertThat(res.getContentAsString()).containsAnyOf("STOCK_UNAVAILABLE", "CHECKOUT_NOT_READY");
                refused++;
            }
        }
        pool.shutdown();
        assertThat(created).isEqualTo(3);
        assertThat(refused).isEqualTo(5);
        var s = stockQuery.stockOf(List.of(f.variant())).get(f.variant());
        assertThat(s.reserved()).isEqualTo(3);
        assertThat(s.available()).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from orders o join order_items i on i.order_id = o.id where i.variant_id = ?""",
                Long.class, f.variant())).isEqualTo(3);
        // the refused customers keep their cart items (whole checkout rolled back)
        int keptCarts = 0;
        for (Account c : customers) {
            String cart = mvc.perform(as(get("/api/v1/cart"), c)).andReturn().getResponse().getContentAsString();
            keptCarts += ((Number) JsonPath.read(cart, "$.itemCount")).intValue();
        }
        assertThat(keptCarts).isEqualTo(5);
    }

    @Test
    void concurrentRepeatsOfOneCheckoutCreateOneOrderReservationAndObligation() throws Exception {
        Fixture f = fixture(10);
        Account c = OrderTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        addToCart(mvc, c, f.variant(), 2, null);
        String json = checkoutJson(cartRevision(mvc, c), f.district(), f.areaId(), f.date(), "COD", "3000.00");
        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> results = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            results.add(pool.submit((Callable<MockHttpServletResponse>) () -> {
                start.await();
                return place(c, "key-double-click-" + f.variant(), json);
            }));
        }
        start.countDown();
        Set<String> refs = new HashSet<>();
        int created = 0;
        for (Future<MockHttpServletResponse> r : results) {
            MockHttpServletResponse res = r.get();
            assertThat(res.getStatus()).isIn(200, 201);
            created += res.getStatus() == 201 ? 1 : 0;
            refs.add(JsonPath.read(res.getContentAsString(), "$.standardOrder.reference"));
        }
        pool.shutdown();
        assertThat(created).isEqualTo(1);
        assertThat(refs).hasSize(1);
        String ref = refs.iterator().next();
        assertThat(jdbc.queryForObject("select count(*) from orders where customer_id = ?", Long.class, c.id()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, ref)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from inventory_reservations where reference_id = ?",
                Long.class, ref)).isEqualTo(1);
        assertThat(stockQuery.stockOf(List.of(f.variant())).get(f.variant()).reserved()).isEqualTo(2);
        // a different key after success finds an empty cart (no duplicate order)
        mvc.perform(as(post("/api/v1/orders"), c).header("Idempotency-Key", "key-second-" + f.variant())
                .content(json)).andExpect(jsonPath("$.code").value("CART_EMPTY"));
    }

    @Test
    void failedCheckoutRollsBackEverythingAndKeepsTheCart() throws Exception {
        Fixture f = fixture(1);
        Account c = OrderTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        addToCart(mvc, c, f.variant(), 1, null);
        // another buyer takes the last unit after this cart was reviewed
        Account first = OrderTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        addToCart(mvc, first, f.variant(), 1, null);
        assertThat(place(first, "key-first-" + f.variant(), checkoutJson(cartRevision(mvc, first), f.district(),
                f.areaId(), f.date(), "COD", null)).getStatus()).isEqualTo(201);
        long rev = cartRevision(mvc, c);
        MockHttpServletResponse res = place(c, "key-late-" + f.variant(),
                checkoutJson(rev, f.district(), f.areaId(), f.date(), "COD", null));
        assertThat(res.getStatus()).isEqualTo(422);
        // nothing committed: no order, no obligation, no idempotency record, cart unchanged
        assertThat(jdbc.queryForObject("select count(*) from orders where customer_id = ?", Long.class, c.id()))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where customer_id = ?", Long.class,
                c.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from checkout_requests where customer_id = ?", Long.class,
                c.id())).isZero();
        assertThat(cartRevision(mvc, c)).isEqualTo(rev);
        mvc.perform(as(get("/api/v1/cart"), c)).andExpect(jsonPath("$.itemCount").value(1));
    }
}
