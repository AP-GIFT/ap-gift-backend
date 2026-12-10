package com.apgift.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.finance.api.OrderType;
import com.apgift.finance.api.PaymentContracts.ObligationRequest;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.finance.api.PaymentStatus;
import com.apgift.finance.api.StripeCheckoutService;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.apgift.finance.stripe.StripeAttempts.Attempt;
import com.apgift.finance.stripe.StripeGateway;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.order.CustomerOrder.AddressSnapshot;
import com.apgift.orders.order.CustomerOrder.Contact;
import com.apgift.orders.order.CustomerOrder.DeliverySnapshot;
import com.apgift.orders.order.CustomerOrder.Recipient;
import com.apgift.orders.order.OrderRepository;
import com.apgift.orders.order.OrderStatus;
import com.stripe.model.Charge;
import com.stripe.model.PaymentIntent;
import com.stripe.model.checkout.Session;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "STRIPE_ENABLED=true", "STRIPE_SECRET_KEY=sk_test_local_fixture", "STRIPE_WEBHOOK_SECRET=whsec_local_fixture"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class StripeCheckoutIntegrationTest {

    private static final String WEBHOOK = "/api/v1/webhooks/stripe";
    private static final BigDecimal TOTAL = new BigDecimal("1240.35");
    private static final String WEBHOOK_KEY = "whsec_local_fixture";

    @DynamicPropertySource
    static void localDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TEST_DB_URL"));
        registry.add("spring.flyway.url", () -> System.getenv("TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
        registry.add("app.security.jwt.secret", () -> "stripe-test-local-only-long-jwt-fixture");
        registry.add("app.security.owner.email", () -> "");
        registry.add("app.security.owner.password", () -> "");
    }

    @Autowired private UserRepository users;
    @Autowired private OrderRepository orders;
    @Autowired private PaymentObligationService obligations;
    @Autowired private PaymentObligationRepository obligationRows;
    @Autowired private PaymentTransactionRepository ledger;
    @Autowired private StripeCheckoutService checkout;
    @Autowired private JdbcClient db;
    @Autowired private MockMvc mvc;
    @MockitoSpyBean private StripeGateway gateway;

    private long customerId;
    private long orderId;
    private long obligationId;
    private String reference;

    @BeforeEach
    void customer() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        customerId = users.saveAndFlush(new User("Sandbox customer", suffix + "@test.apgift.local",
                "+9477" + String.format("%07d", Math.floorMod(suffix.hashCode(), 10_000_000)),
                "fixturePasswordHash", UserRole.CUSTOMER)).getId();
        reference = "APG-STRIPE-" + suffix;
    }

    @AfterEach
    void cleanup() {
        db.sql("delete from stripe_checkout_attempts where obligation_id = ?").param(obligationId).update();
        db.sql("delete from payment_transactions where obligation_id = ?").param(obligationId).update();
        db.sql("delete from payment_obligations where id = ?").param(obligationId).update();
        if (orderId != 0) {
            orders.deleteById(orderId);
        }
        users.deleteById(customerId);
    }

    @Test
    void concurrentCheckoutAndReplayedSignedWebhookProduceOneLedgerPayment() throws Exception {
        createObligation(OrderType.STANDARD);
        var requests = new ConcurrentHashMap<UUID, Attempt>();
        var barrier = new CyclicBarrier(2);
        doAnswer(call -> {
            Attempt attempt = call.getArgument(0);
            requests.put(attempt.id(), attempt);
            barrier.await(10, TimeUnit.SECONDS);
            return session(attempt, "open", false);
        }).when(gateway).create(any(), eq(reference));

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> checkout.checkout(reference, customerId, true));
            var second = pool.submit(() -> checkout.checkout(reference, customerId, true));
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(requests).hasSize(1);
        Attempt attempt = requests.values().iterator().next();
        assertThat(attempt.amountMinor()).isEqualTo(124035L);
        assertThat(ledger.findByObligationIdOrderByCreatedAtAsc(obligationId)).isEmpty();
        assertThatThrownBy(() -> checkout.checkout(reference, customerId + 1, true))
                .extracting("code").isEqualTo("PAYMENT_NOT_FOUND");
        assertThatThrownBy(() -> obligations.cancelForOrder(orderId, "Cancellation"))
                .extracting("code").isEqualTo("STRIPE_CHECKOUT_ACTIVE");

        Session paid = session(attempt, "complete", true);
        String body = eventBody(paid, attempt);
        doReturn(paid).when(gateway).retrieve(paid.getId());
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Stripe-Signature", "t=123,v1=incorrect")).andExpect(status().isBadRequest());
        assertThat(ledger.findByObligationIdOrderByCreatedAtAsc(obligationId)).isEmpty();

        paid.setAmountTotal(124036L);
        deliver(body, 409);
        assertThat(obligations.summaryForOrder(orderId, reference).status()).isEqualTo(PaymentStatus.PENDING);

        paid.setAmountTotal(124035L);
        deliver(body, 204);
        deliver(body, 204);
        assertThat(checkout.checkout(reference, customerId, true).state()).isEqualTo("PAID");
        assertThat(ledger.findByObligationIdOrderByCreatedAtAsc(obligationId)).singleElement().satisfies(row -> {
            assertThat(row.getAmount()).isEqualByComparingTo(TOTAL);
            assertThat(row.getReference()).isEqualTo(paid.getPaymentIntent());
            assertThat(row.getRecordedBy()).isNull();
        });
        obligations.requireStripePaidForDispatch(orderId);
    }

    @Test
    void acceptedQuoteReusesOpenSessionAndReplacesOnlyAnExpiredSession() throws Exception {
        assertThatThrownBy(() -> obligations.createForConfirmedOrder(new ObligationRequest(orderId, reference,
                customerId, OrderType.CUSTOM, PaymentMethod.STRIPE, TOTAL, false, reference)))
                .extracting("code").isEqualTo("QUOTATION_NOT_ACCEPTED");
        createObligation(OrderType.CUSTOM);
        var sessions = new ConcurrentHashMap<String, Session>();
        doAnswer(call -> {
            Session session = session(call.getArgument(0), "open", false);
            sessions.put(session.getId(), session);
            return session;
        }).when(gateway).create(any(), eq(reference));
        doAnswer(call -> sessions.get(call.<String>getArgument(0))).when(gateway).retrieve(any());

        var original = checkout.checkout(reference, customerId, true);
        assertThat(checkout.checkout(reference, customerId, false).state()).isEqualTo("PENDING");
        assertThat(checkout.checkout(reference, customerId, true)).isEqualTo(original);
        assertThat(sessions).hasSize(1);
        sessions.values().iterator().next().setStatus("expired");
        var replacement = checkout.checkout(reference, customerId, true);
        assertThat(replacement.url()).isNotEqualTo(original.url());
        assertThat(sessions).hasSize(2);
        Session paid = sessions.values().stream().filter(s -> "open".equals(s.getStatus())).findFirst().orElseThrow();
        markCaptured(paid, "pi_" + paid.getId());
        assertThat(checkout.checkout(reference, customerId, false).state()).isEqualTo("PAID");
        assertThat(ledger.findByObligationIdOrderByCreatedAtAsc(obligationId)).hasSize(1);
    }

    private void createObligation(OrderType type) {
        LocalDate deliveryDate = LocalDate.now().plusDays(3);
        Instant now = Instant.now();
        var order = new CustomerOrder(reference, UUID.randomUUID(),
                com.apgift.orders.order.OrderType.valueOf(type.name()), OrderStatus.CONFIRMED, customerId,
                new Contact("Sandbox customer", "+94771111111", null),
                new Recipient(true, "Sandbox customer", "+94771111111", null),
                new AddressSnapshot(null, "Fixture address", null, "Colombo", "Colombo", null, null),
                new DeliverySnapshot(null, null, new BigDecimal("200.00"), deliveryDate),
                PaymentMethod.STRIPE.name(), now);
        order.confirm(now, deliveryDate, TOTAL, type == OrderType.CUSTOM ? "QUOTE-FIXTURE" : null);
        orderId = orders.saveAndFlush(order).getId();
        obligations.createForConfirmedOrder(new ObligationRequest(orderId, reference, customerId, type,
                PaymentMethod.STRIPE, TOTAL, type == OrderType.CUSTOM, reference));
        obligationId = obligationRows.findByOrderId(orderId).orElseThrow().getId();
    }

    private Session session(Attempt attempt, String state, boolean paid) {
        Session session = new Session();
        session.setId("cs_test_" + attempt.id());
        session.setLivemode(false);
        session.setMode("payment");
        session.setClientReferenceId(reference);
        session.setMetadata(Map.of("apgift_attempt", attempt.id().toString()));
        session.setExpiresAt(attempt.expiresAt().getEpochSecond());
        session.setCurrency("lkr");
        session.setAmountTotal(attempt.amountMinor());
        session.setStatus(state);
        session.setPaymentStatus(paid ? "paid" : "unpaid");
        session.setUrl("https://checkout.stripe.com/c/pay/" + session.getId());
        if (paid) {
            markCaptured(session, "pi_" + attempt.id());
        }
        return session;
    }

    private void markCaptured(Session session, String intentId) {
        var charge = new Charge();
        charge.setId("ch_" + intentId);
        charge.setPaid(true);
        charge.setCaptured(true);
        charge.setAmountCaptured(session.getAmountTotal());
        charge.setCreated(Instant.now().getEpochSecond());
        var intent = new PaymentIntent();
        intent.setId(intentId);
        intent.setStatus("succeeded");
        intent.setCurrency("lkr");
        intent.setLivemode(false);
        intent.setAmountReceived(session.getAmountTotal());
        intent.setLatestChargeObject(charge);
        session.setPaymentIntentObject(intent);
        session.setStatus("complete");
        session.setPaymentStatus("paid");
    }

    private String eventBody(Session session, Attempt attempt) {
        return """
                {"id":"evt_fixture","object":"event","type":"checkout.session.completed","livemode":false,
                 "data":{"object":{"id":"%s","object":"checkout.session","metadata":{"apgift_attempt":"%s"}}}}
                """.formatted(session.getId(), attempt.id());
    }

    private void deliver(String body, int expected) throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(WEBHOOK_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String digest = HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Stripe-Signature", "t=" + timestamp + ",v1=" + digest)).andExpect(status().is(expected));
    }
}
