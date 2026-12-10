package com.apgift.finance;

import static org.assertj.core.api.Assertions.assertThat;

import com.apgift.finance.api.OrderCostingService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Profit margin rules: decimal arithmetic, 2 decimals HALF_UP, safe with zero sales. */
class OrderProfitMathTest {

    @Test
    void marginIsProfitOverSalesTimesHundredRoundedHalfUp() {
        assertThat(OrderCostingService.margin(new BigDecimal("3140.00"), new BigDecimal("4700.00")))
                .isEqualByComparingTo("66.81");
        assertThat(OrderCostingService.margin(new BigDecimal("1.00"), new BigDecimal("3.00")))
                .isEqualByComparingTo("33.33");
        assertThat(OrderCostingService.margin(new BigDecimal("2.00"), new BigDecimal("3.00")))
                .isEqualByComparingTo("66.67");
        assertThat(OrderCostingService.margin(new BigDecimal("-500.00"), new BigDecimal("1000.00")))
                .isEqualByComparingTo("-50.00");
    }

    @Test
    void zeroOrMissingSalesGiveNoMargin() {
        assertThat(OrderCostingService.margin(new BigDecimal("-100.00"), BigDecimal.ZERO)).isNull();
        assertThat(OrderCostingService.margin(new BigDecimal("0.00"), new BigDecimal("0.00"))).isNull();
        assertThat(OrderCostingService.margin(null, new BigDecimal("10.00"))).isNull();
        assertThat(OrderCostingService.margin(new BigDecimal("1.00"), null)).isNull();
    }
}
