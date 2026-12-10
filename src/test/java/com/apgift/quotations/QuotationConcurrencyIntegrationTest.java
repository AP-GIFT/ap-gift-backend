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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.inventory.api.InventoryQueryService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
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
 * Real commits (no test transaction): duplicate concurrent acceptance and two customers accepting quotations for the
 * last unit. Proves acceptance, stock reservation, payment obligation and order confirmation commit or roll back
 * together. Runs only on a disposable local database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = QuotationTestSupport.LOCAL_ONLY)
class QuotationConcurrencyIntegrationTest {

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

    @AfterEach
    void removeCommittedOwner() {
        jdbc.update("update products set status = 'ARCHIVED' where name like 'Race % M5 %'");
        jdbc.update("delete from auth_sessions where user_id in (select id from users where role = 'OWNER' and email like '%"
                + QuotationTestSupport.EMAIL_DOMAIN + "')");
        jdbc.update("delete from users where role = 'OWNER' and email like '%" + QuotationTestSupport.EMAIL_DOMAIN + "'");
    }

    private record Fixture(Account owner, long bear, long mug, long areaId, String district, String date) {
    }

    private Fixture fixture(int bears) throws Exception {
        Account owner = QuotationTestSupport.account(mvc, users, encoder, UserRole.OWNER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String n = Long.toString(System.nanoTime());
        long bear = product(mvc, owner, category, "Race Bear M5 " + n, "FIXED_PRICE", "STOCKED",
                "[{\"color\":\"Pink\",\"price\":\"1500.00\"}]", "[]")[0];
        long mug = product(mvc, owner, category, "Race Mug M5 " + n, "FIXED_PRICE", "MADE_TO_ORDER",
                "[{\"color\":\"White\",\"price\":\"1200.00\"}]",
                "[{\"key\":\"name\",\"label\":\"Name\",\"type\":\"TEXT\",\"required\":true,\"maxLength\":20}]")[0];
        stock(mvc, owner, bear, bears, "OPENING_STOCK");
        String district = "M5C" + n.substring(n.length() - 7);
        long areaId = area(mvc, owner, district, "250.00");
        return new Fixture(owner, bear, mug, areaId, district, earliestDate(mvc, areaId, bear, mug));
    }

    /** A sent quotation (mug + one bear) for a new customer's custom request; returns {quotationId, order ref}. */
    private Object[] sentQuotation(Fixture f, Account customer, String key) throws Exception {
        String ref = customRequest(mvc, customer, f.mug(), 1, f.district(), f.areaId(), f.date(), key);
        long id = num(body(mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/quotations"), f.owner()))
                .andExpect(status().isCreated())), "$.id");
        mvc.perform(as(patch("/api/v1/admin/quotations/" + id + "/draft"), f.owner()).content("""
                {"items":[{"sourceItemReference":"%s/1","quantity":1,"unitPrice":"1200.00"},
                          {"variantId":%d,"quantity":1,"unitPrice":"1500.00"}],
                 "charges":[{"type":"DELIVERY","amount":"250.00"}],"proposedDeliveryDate":"%s"}"""
                .formatted(ref, f.bear(), f.date()))).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/admin/quotations/" + id + "/send"), f.owner())).andExpect(status().isOk());
        return new Object[] {id, ref};
    }

    private MockHttpServletResponse accept(Account customer, long id) throws Exception {
        return mvc.perform(as(post("/api/v1/quotations/" + id + "/decision"), customer)
                .content("{\"decision\":\"ACCEPTED\",\"versionNumber\":1}")).andReturn().getResponse();
    }

    @Test
    void repeatedConcurrentAcceptanceConfirmsOnce() throws Exception {
        Fixture f = fixture(5);
        Account customer = QuotationTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        Object[] q = sentQuotation(f, customer, "key-m5-dup-" + f.bear());
        long id = (Long) q[0];
        String ref = (String) q[1];
        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> results = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            results.add(pool.submit((Callable<MockHttpServletResponse>) () -> {
                start.await();
                return accept(customer, id);
            }));
        }
        start.countDown();
        int ok = 0;
        for (Future<MockHttpServletResponse> r : results) {
            MockHttpServletResponse res = r.get();
            if (res.getStatus() == 200) {
                ok++;
            } else {
                assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(409);
                assertThat(res.getContentAsString()).contains("QUOTATION_ALREADY_DECIDED");
            }
        }
        pool.shutdown();
        assertThat(ok).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from quotation_decisions where quotation_id = ?", Long.class,
                id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, ref)).isEqualTo(1);
        assertThat(stockQuery.stockOf(List.of(f.bear())).get(f.bear()).reserved()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from orders where reference = ?", String.class, ref))
                .isEqualTo("CONFIRMED");
    }

    @Test
    void twoAcceptancesForTheLastUnitConfirmOneAndRollBackTheOtherCompletely() throws Exception {
        Fixture f = fixture(1);
        Account a = QuotationTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        Account b = QuotationTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        Object[] qa = sentQuotation(f, a, "key-m5-ra-" + f.bear());
        Object[] qb = sentQuotation(f, b, "key-m5-rb-" + f.bear());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<MockHttpServletResponse> ra = pool.submit(() -> {
            start.await();
            return accept(a, (Long) qa[0]);
        });
        Future<MockHttpServletResponse> rb = pool.submit(() -> {
            start.await();
            return accept(b, (Long) qb[0]);
        });
        start.countDown();
        MockHttpServletResponse resA = ra.get();
        MockHttpServletResponse resB = rb.get();
        pool.shutdown();
        List<MockHttpServletResponse> all = List.of(resA, resB);
        assertThat(all.stream().filter(r -> r.getStatus() == 200).count()).isEqualTo(1);
        MockHttpServletResponse failed = all.stream().filter(r -> r.getStatus() != 200).findFirst().orElseThrow();
        assertThat(failed.getStatus()).as(failed.getContentAsString()).isEqualTo(422);
        assertThat(failed.getContentAsString()).containsAnyOf("STOCK_UNAVAILABLE", "QUOTATION_ITEM_UNAVAILABLE");
        String loserRef = (String) (failed == resA ? qa[1] : qb[1]);
        long loserId = (Long) (failed == resA ? qa[0] : qb[0]);
        // the loser has no decision, no obligation, no reservation and is still waiting for acceptance
        assertThat(jdbc.queryForObject("select status from orders where reference = ?", String.class, loserRef))
                .isEqualTo("AWAITING_CUSTOMER_ACCEPTANCE");
        assertThat(jdbc.queryForObject("select status from quotations where id = ?", String.class, loserId))
                .isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select count(*) from quotation_decisions where quotation_id = ?", Long.class,
                loserId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payment_obligations where order_reference = ?",
                Long.class, loserRef)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from inventory_reservations where reference_id = ?",
                Long.class, loserRef)).isZero();
        var s = stockQuery.stockOf(List.of(f.bear())).get(f.bear());
        assertThat(s.reserved()).isEqualTo(1);
        assertThat(s.available()).isZero();
    }
}
