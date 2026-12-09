package com.apgift.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.apgift.common.exception.ApiException;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.api.PaymentMethodValidator;
import com.apgift.finance.api.PaymentStatus;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.finance.payment.PaymentTransaction;
import com.apgift.finance.payment.TransactionKind;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pure money rules: exact decimals, net paid, outstanding and derived payment status. */
class OutstandingBalanceTest {

    private static PaymentTransaction tx(TransactionKind kind, String amount) {
        return new PaymentTransaction(1L, kind, PaymentMethod.BANK_TRANSFER, new BigDecimal(amount), LocalDate.now(),
                null, null, "k" + System.nanoTime(), 1L, null, Instant.now());
    }

    @Test
    void decimalSumsAreExact() {
        // 0.1 + 0.2 is exactly 0.30, unlike binary floating point
        BigDecimal paid = OutstandingBalance.netPaid(List.of(tx(TransactionKind.PAYMENT, "0.10"),
                tx(TransactionKind.PAYMENT, "0.20")));
        assertThat(paid).isEqualByComparingTo("0.30");
        assertThat(paid.scale()).isEqualTo(2);
        assertThat(OutstandingBalance.outstanding(new BigDecimal("6900.00"), new BigDecimal("2500.55")))
                .isEqualTo(new BigDecimal("4399.45"));
    }

    @Test
    void refundsReduceNetPaidAndOutstandingNeverNegative() {
        BigDecimal paid = OutstandingBalance.netPaid(List.of(tx(TransactionKind.PAYMENT, "1000.00"),
                tx(TransactionKind.REFUND, "250.25")));
        assertThat(paid).isEqualTo(new BigDecimal("749.75"));
        assertThat(OutstandingBalance.outstanding(new BigDecimal("500.00"), new BigDecimal("600.00")))
                .isEqualTo(new BigDecimal("0.00"));
        assertThat(OutstandingBalance.netPaid(List.of())).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void statusComesFromVerifiedMoneyNotFromReceipts() {
        BigDecimal due = new BigDecimal("6900.00");
        assertThat(OutstandingBalance.status(due, BigDecimal.ZERO, false)).isEqualTo(PaymentStatus.PENDING);
        assertThat(OutstandingBalance.status(due, BigDecimal.ZERO, true))
                .isEqualTo(PaymentStatus.AWAITING_VERIFICATION);
        assertThat(OutstandingBalance.status(due, new BigDecimal("100.00"), false))
                .isEqualTo(PaymentStatus.PARTIALLY_PAID);
        assertThat(OutstandingBalance.status(due, new BigDecimal("6900.00"), true)).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void amountsMustBePositiveWithAtMostTwoDecimals() {
        assertThat(OutstandingBalance.requireAmount(new BigDecimal("6900.5"), "x")).isEqualTo(new BigDecimal("6900.50"));
        assertThat(OutstandingBalance.requireAmount(new BigDecimal("10.000"), "x")).isEqualTo(new BigDecimal("10.00"));
        assertThatThrownBy(() -> OutstandingBalance.requireAmount(new BigDecimal("10.005"), "x"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("AMOUNT_PRECISION");
        assertThatThrownBy(() -> OutstandingBalance.requireAmount(BigDecimal.ZERO, "x"))
                .extracting("code").isEqualTo("AMOUNT_INVALID");
        assertThatThrownBy(() -> OutstandingBalance.requireAmount(null, "x")).extracting("code")
                .isEqualTo("AMOUNT_INVALID");
        assertThatThrownBy(() -> OutstandingBalance.requireAmount(new BigDecimal("10000000000.00"), "x"))
                .extracting("code").isEqualTo("AMOUNT_TOO_LARGE");
    }

    @Test
    void onlyCodAndBankTransferAreSupported() {
        PaymentMethodValidator validator = new PaymentMethodValidator(null);
        assertThat(validator.parse("cod")).isEqualTo(PaymentMethod.COD);
        assertThat(validator.parse(" bank_transfer ")).isEqualTo(PaymentMethod.BANK_TRANSFER);
        assertThatThrownBy(() -> validator.parse("CARD")).extracting("code").isEqualTo("PAYMENT_METHOD_NOT_SUPPORTED");
        assertThatThrownBy(() -> validator.parse(" ")).extracting("code").isEqualTo("PAYMENT_METHOD_REQUIRED");
    }
}
