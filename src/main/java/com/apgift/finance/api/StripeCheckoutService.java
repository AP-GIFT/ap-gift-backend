package com.apgift.finance.api;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.AuditEntry;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.util.BusinessTime;
import com.apgift.finance.payment.PaymentObligation;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentTransaction;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.apgift.finance.stripe.StripeAttempts;
import com.apgift.finance.stripe.StripeAttempts.Attempt;
import com.apgift.finance.stripe.StripeAttempts.Status;
import com.apgift.finance.stripe.StripeGateway;
import com.apgift.finance.stripe.StripeSandbox;
import com.stripe.model.checkout.Session;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StripeCheckoutService {

    public record Checkout(String state, String url) {
    }

    private record Preparation(Attempt attempt, Checkout result) {
    }

    private final StripeAttempts attempts;
    private final StripeGateway gateway;
    private final StripeSandbox sandbox;
    private final PaymentObligationRepository obligations;
    private final PaymentTransactionRepository payments;
    private final PaymentObligationService finance;
    private final BusinessTime time;
    private final AuditLogService audit;
    private final TransactionTemplate tx;

    public StripeCheckoutService(StripeAttempts attempts, StripeGateway gateway, StripeSandbox sandbox,
            PaymentObligationRepository obligations,
            PaymentTransactionRepository payments, PaymentObligationService finance, BusinessTime time,
            AuditLogService audit, TransactionTemplate tx) {
        this.attempts = attempts;
        this.gateway = gateway;
        this.sandbox = sandbox;
        this.obligations = obligations;
        this.payments = payments;
        this.finance = finance;
        this.time = time;
        this.audit = audit;
        this.tx = tx;
    }

    /** Saves the attempt before Stripe I/O, so a timeout or concurrent tab reuses the same provider key. */
    public Checkout checkout(String reference, long customerId, boolean start) {
        for (int tries = 0; tries < 2; tries++) {
            Preparation work = tx.execute(s -> prepare(reference, customerId, start));
            if (work.result() != null) {
                return work.result();
            }
            Attempt attempt = work.attempt();
            Session session;
            if (attempt.sessionId() != null) {
                session = gateway.retrieve(attempt.sessionId());
            } else {
                session = gateway.create(attempt, reference);
            }
            Checkout result = tx.execute(s -> apply(attempt, session, start));
            if (!"EXPIRED".equals(result.state()) || !start) {
                return result;
            }
        }
        throw new ConflictException("STRIPE_RETRY", "The card session has expired. Please try again.");
    }

    public void webhook(String body, String signature) {
        gateway.signedSessionId(body, signature).ifPresent(id -> {
            Session session = gateway.retrieve(id);
            gateway.attemptId(session).flatMap(attempts::find)
                    .ifPresent(attempt -> tx.executeWithoutResult(s -> apply(attempt, session, false)));
        });
    }

    private Preparation prepare(String reference, long customerId, boolean start) {
        PaymentObligation o = obligations.lockByOrderReference(reference)
                .filter(row -> row.getCustomerId().equals(customerId) && row.getPaymentMethod() == PaymentMethod.STRIPE)
                .orElseThrow(PaymentObligationService::notFound);
        if (o.getStatus() == PaymentStatus.PAID) {
            return status("PAID");
        }
        if (o.getStatus() == PaymentStatus.CANCELLED || attempts.wasPaid(o.getId())) {
            return status("CLOSED");
        }
        if (!sandbox.enabled()) {
            return status("UNAVAILABLE");
        }
        Attempt attempt = attempts.active(o.getId()).orElse(null);
        var now = time.now();
        if (attempt != null && attempt.sessionId() == null && !now.isBefore(attempt.expiresAt())) {
            // No Stripe URL can be returned to the customer until its session ID has been committed.
            attempts.update(attempt, null, Status.EXPIRED);
            attempt = null;
        }
        if (!start && (attempt == null || attempt.sessionId() == null)) {
            return status("PENDING");
        }
        if (attempt == null) {
            BigDecimal outstanding = finance.summarize(o).outstanding();
            long amount = outstanding.movePointRight(2).longValueExact();
            attempt = attempts.create(o.getId(), amount, now.plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));
        }
        if (attempt.sessionId() == null && !now.isBefore(attempt.expiresAt().minus(31, ChronoUnit.MINUTES))) {
            // Stripe requires a minimum lifetime for fresh creates. The same request may still be in flight.
            return status("PENDING");
        }
        return new Preparation(attempt, null);
    }

    private Checkout apply(Attempt previous, Session session, boolean redirect) {
        PaymentObligation o = obligations.lockById(previous.obligationId()).orElseThrow();
        Attempt attempt = attempts.find(previous.id()).orElseThrow();
        verify(attempt, o, session);
        boolean paid = "paid".equals(session.getPaymentStatus()) && "complete".equals(session.getStatus());
        if (attempt.status() == Status.PAID) {
            return new Checkout(o.getStatus() == PaymentStatus.PAID ? "PAID" : "CLOSED", null);
        }
        if (attempt.status() == Status.EXPIRED && !paid) {
            return new Checkout("EXPIRED", null);
        }
        if (paid) {
            capture(attempt, o, session);
            return new Checkout("PAID", null);
        }
        if ("expired".equals(session.getStatus()) && "unpaid".equals(session.getPaymentStatus())) {
            attempts.update(attempt, session.getId(), Status.EXPIRED);
            return new Checkout("EXPIRED", null);
        }
        attempts.update(attempt, session.getId(), Status.ACTIVE);
        String url = redirect && "open".equals(session.getStatus()) && "unpaid".equals(session.getPaymentStatus())
                && time.now().isBefore(attempt.expiresAt()) ? session.getUrl() : null;
        return new Checkout(url != null ? "REDIRECT" : "PENDING", url);
    }

    private void capture(Attempt attempt, PaymentObligation o, Session session) {
        var intent = session.getPaymentIntentObject();
        var charge = intent == null ? null : intent.getLatestChargeObject();
        BigDecimal amount = BigDecimal.valueOf(attempt.amountMinor(), 2);
        if (intent == null || intent.getId() == null || !intent.getId().startsWith("pi_")
                || !Boolean.FALSE.equals(intent.getLivemode()) || !"succeeded".equals(intent.getStatus())
                || !"lkr".equals(intent.getCurrency()) || !Objects.equals(intent.getAmountReceived(), attempt.amountMinor())
                || charge == null || !Boolean.TRUE.equals(charge.getPaid()) || !Boolean.TRUE.equals(charge.getCaptured())
                || !Objects.equals(charge.getAmountCaptured(), attempt.amountMinor()) || charge.getCreated() == null
                || attempt.status() != Status.ACTIVE
                || o.getStatus() == PaymentStatus.CANCELLED
                || finance.summarize(o).outstanding().compareTo(amount) != 0) {
            throw mismatch();
        }
        var receivedOn = Instant.ofEpochSecond(charge.getCreated()).atZone(time.zone()).toLocalDate();
        var recorded = payments.saveAndFlush(PaymentTransaction.stripeCapture(o.getId(), amount, receivedOn,
                intent.getId(), time.now()));
        attempts.update(attempt, session.getId(), Status.PAID);
        finance.refreshStatus(o);
        audit.record(new AuditEntry("STRIPE_SANDBOX_PAYMENT_VERIFIED", null, "SYSTEM", "PAYMENT_TRANSACTION",
                recorded.getId(), null, Map.of("orderReference", o.getOrderReference(), "amount", amount.toPlainString())));
    }

    private void verify(Attempt attempt, PaymentObligation o, Session session) {
        if (!Boolean.FALSE.equals(session.getLivemode()) || session.getId() == null || !session.getId().startsWith("cs_test_")
                || !"payment".equals(session.getMode()) || !"lkr".equals(session.getCurrency())
                || !Objects.equals(session.getAmountTotal(), attempt.amountMinor())
                || !Objects.equals(session.getExpiresAt(), attempt.expiresAt().getEpochSecond())
                || !Objects.equals(session.getClientReferenceId(), o.getOrderReference())
                || gateway.attemptId(session).filter(attempt.id()::equals).isEmpty()
                || attempt.sessionId() != null && !attempt.sessionId().equals(session.getId())) {
            throw mismatch();
        }
    }

    private static ConflictException mismatch() {
        return new ConflictException("STRIPE_PAYMENT_MISMATCH",
                "This Stripe payment could not be verified. Please contact AP Gift with your order reference.");
    }

    private static Preparation status(String state) {
        return new Preparation(null, new Checkout(state, null));
    }
}
