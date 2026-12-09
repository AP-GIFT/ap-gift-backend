package com.apgift.orders;

import static com.apgift.orders.order.OrderStatus.AWAITING_CUSTOMER_ACCEPTANCE;
import static com.apgift.orders.order.OrderStatus.CANCELLED;
import static com.apgift.orders.order.OrderStatus.COMPLETED;
import static com.apgift.orders.order.OrderStatus.CONFIRMED;
import static com.apgift.orders.order.OrderStatus.DECLINED;
import static com.apgift.orders.order.OrderStatus.DISPATCHED;
import static com.apgift.orders.order.OrderStatus.PREPARING;
import static com.apgift.orders.order.OrderStatus.READY_FOR_DISPATCH;
import static com.apgift.orders.order.OrderStatus.SUBMITTED;
import static com.apgift.orders.order.OrderStatus.UNDER_REVIEW;
import static com.apgift.orders.order.OrderType.CUSTOM;
import static com.apgift.orders.order.OrderType.STANDARD;
import static org.assertj.core.api.Assertions.assertThat;

import com.apgift.orders.order.OrderLifecycleRules;
import org.junit.jupiter.api.Test;

class OrderLifecycleRulesTest {

    @Test
    void standardPathMovesOneStageAtATime() {
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, CONFIRMED, PREPARING)).isTrue();
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, PREPARING, READY_FOR_DISPATCH)).isTrue();
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, READY_FOR_DISPATCH, DISPATCHED)).isTrue();
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, DISPATCHED, COMPLETED)).isTrue();
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, CONFIRMED, DISPATCHED)).isFalse();
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, PREPARING, CONFIRMED)).isFalse();
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, COMPLETED, PREPARING)).isFalse();
    }

    @Test
    void customRequestsNeedQuotationAcceptanceBeforeConfirmation() {
        assertThat(OrderLifecycleRules.ownerMayMove(CUSTOM, SUBMITTED, UNDER_REVIEW)).isTrue();
        assertThat(OrderLifecycleRules.ownerMayMove(CUSTOM, UNDER_REVIEW, CONFIRMED)).isFalse();
        assertThat(OrderLifecycleRules.ownerMayMove(CUSTOM, UNDER_REVIEW, AWAITING_CUSTOMER_ACCEPTANCE)).isFalse();
        assertThat(OrderLifecycleRules.quotationMayMove(CUSTOM, UNDER_REVIEW, AWAITING_CUSTOMER_ACCEPTANCE)).isTrue();
        assertThat(OrderLifecycleRules.quotationMayMove(CUSTOM, AWAITING_CUSTOMER_ACCEPTANCE, CONFIRMED)).isTrue();
        assertThat(OrderLifecycleRules.quotationMayMove(CUSTOM, UNDER_REVIEW, CONFIRMED)).isFalse();
        assertThat(OrderLifecycleRules.quotationMayMove(STANDARD, CONFIRMED, CONFIRMED)).isFalse();
        assertThat(OrderLifecycleRules.ownerMayMove(CUSTOM, UNDER_REVIEW, DECLINED)).isTrue();
        assertThat(OrderLifecycleRules.ownerMayMove(STANDARD, CONFIRMED, DECLINED)).isFalse();
        assertThat(OrderLifecycleRules.ownerMayMove(CUSTOM, CONFIRMED, DECLINED)).isFalse();
    }

    @Test
    void cancellationOnlyBeforeTheOrderLeavesTheShop() {
        assertThat(OrderLifecycleRules.mayCancel(SUBMITTED)).isTrue();
        assertThat(OrderLifecycleRules.mayCancel(READY_FOR_DISPATCH)).isTrue();
        assertThat(OrderLifecycleRules.mayCancel(DISPATCHED)).isFalse();
        assertThat(OrderLifecycleRules.mayCancel(COMPLETED)).isFalse();
        assertThat(OrderLifecycleRules.mayCancel(CANCELLED)).isFalse();
        assertThat(OrderLifecycleRules.ownerTargets(STANDARD, READY_FOR_DISPATCH))
                .containsExactly(DISPATCHED, COMPLETED);
    }
}
