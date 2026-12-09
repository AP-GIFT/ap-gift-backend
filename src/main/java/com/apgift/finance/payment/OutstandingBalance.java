package com.apgift.finance.payment;

import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.Money;
import com.apgift.finance.api.PaymentStatus;
import java.math.BigDecimal;
import java.util.Collection;

/**
 * Module 7 is the only place that calculates customer balances. Outstanding balance = amount due - net verified
 * payments (payments minus refunds). Exact BigDecimal arithmetic at scale 2, never floating point.
 */
public final class OutstandingBalance {

    private OutstandingBalance() {
    }

    /** Net verified amount received: PAYMENT rows add, REFUND rows subtract. */
    public static BigDecimal netPaid(Collection<PaymentTransaction> transactions) {
        BigDecimal total = BigDecimal.ZERO;
        for (PaymentTransaction t : transactions) {
            total = t.getKind() == TransactionKind.REFUND ? total.subtract(t.getAmount()) : total.add(t.getAmount());
        }
        return Money.of(total);
    }

    /** Amount due minus net paid; never negative because recording more than the outstanding amount is refused. */
    public static BigDecimal outstanding(BigDecimal amountDue, BigDecimal netPaid) {
        BigDecimal result = amountDue.subtract(netPaid);
        return Money.of(result.signum() < 0 ? BigDecimal.ZERO : result);
    }

    /** Status from verified money and pending proofs. A submitted receipt never makes an obligation PAID. */
    public static PaymentStatus status(BigDecimal amountDue, BigDecimal netPaid, boolean proofAwaitingReview) {
        if (netPaid.compareTo(amountDue) >= 0) {
            return PaymentStatus.PAID;
        }
        if (proofAwaitingReview) {
            return PaymentStatus.AWAITING_VERIFICATION;
        }
        return netPaid.signum() > 0 ? PaymentStatus.PARTIALLY_PAID : PaymentStatus.PENDING;
    }

    /**
     * Validates a money amount from a caller: present, positive, at most 2 decimal places and within numeric(12,2).
     * Values are never silently rounded.
     */
    public static BigDecimal requireAmount(BigDecimal amount, String what) {
        if (amount == null || amount.signum() <= 0) {
            throw new BusinessRuleException("AMOUNT_INVALID", what + " must be more than zero.");
        }
        if (amount.stripTrailingZeros().scale() > Money.SCALE) {
            throw new BusinessRuleException("AMOUNT_PRECISION", what + " can have at most 2 decimal places.");
        }
        if (amount.compareTo(new BigDecimal("9999999999.99")) > 0) {
            throw new BusinessRuleException("AMOUNT_TOO_LARGE", what + " is too large.");
        }
        return Money.of(amount);
    }
}
