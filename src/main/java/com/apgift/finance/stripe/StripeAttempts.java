package com.apgift.finance.stripe;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** All changes for an attempt run under its payment obligation's row lock. */
@Repository
public class StripeAttempts {

    public enum Status { ACTIVE, PAID, EXPIRED }

    public record Attempt(UUID id, long obligationId, long amountMinor, Instant expiresAt, String sessionId,
            Status status) {
    }

    private final JdbcClient db;

    public StripeAttempts(JdbcClient db) {
        this.db = db;
    }

    public Optional<Attempt> find(UUID id) {
        return select("id = :value", id);
    }

    public Optional<Attempt> active(long obligationId) {
        return select("obligation_id = :value and status = 'ACTIVE'", obligationId);
    }

    public boolean wasPaid(long obligationId) {
        return select("obligation_id = :value and status = 'PAID'", obligationId).isPresent();
    }

    public Attempt create(long obligationId, long amountMinor, Instant expiresAt) {
        UUID id = UUID.randomUUID();
        db.sql("""
                insert into stripe_checkout_attempts (id, obligation_id, amount_minor, expires_at, status)
                values (:id, :obligation, :amount, :expires, 'ACTIVE')
                """).param("id", id).param("obligation", obligationId).param("amount", amountMinor)
                .param("expires", expiresAt.atOffset(ZoneOffset.UTC)).update();
        return new Attempt(id, obligationId, amountMinor, expiresAt, null, Status.ACTIVE);
    }

    public void update(Attempt attempt, String sessionId, Status status) {
        db.sql("update stripe_checkout_attempts set session_id = :session, status = :status where id = :id")
                .param("session", sessionId).param("status", status.name()).param("id", attempt.id()).update();
    }

    private Optional<Attempt> select(String condition, Object value) {
        return db.sql("""
                select id, obligation_id, amount_minor, expires_at, session_id, status
                from stripe_checkout_attempts where
                """ + condition).param("value", value)
                .query((row, index) -> new Attempt(row.getObject("id", UUID.class), row.getLong("obligation_id"),
                        row.getLong("amount_minor"), row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                        row.getString("session_id"), Status.valueOf(row.getString("status"))))
                .optional();
    }
}
