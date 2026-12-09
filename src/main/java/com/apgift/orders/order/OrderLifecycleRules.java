package com.apgift.orders.order;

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

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for allowed status changes. Pure rules (no database), unit tested.
 *
 * <ul>
 *   <li>Owner moves: SUBMITTED to UNDER_REVIEW, the fulfilment path from CONFIRMED, READY_FOR_DISPATCH to COMPLETED
 *       (customer collection) and DECLINED for unconfirmed custom requests.</li>
 *   <li>Quotation moves (Module 5 through {@code OrderLifecycleService}): to AWAITING_CUSTOMER_ACCEPTANCE, back to
 *       UNDER_REVIEW when the customer asks for changes, and to CONFIRMED only after acceptance.</li>
 *   <li>CANCELLED is allowed from every open status before the order leaves the shop.</li>
 * </ul>
 */
public final class OrderLifecycleRules {

    private static final Map<OrderStatus, Set<OrderStatus>> OWNER_MOVES = Map.of(
            SUBMITTED, EnumSet.of(UNDER_REVIEW, DECLINED),
            UNDER_REVIEW, EnumSet.of(DECLINED),
            AWAITING_CUSTOMER_ACCEPTANCE, EnumSet.of(DECLINED),
            CONFIRMED, EnumSet.of(PREPARING),
            PREPARING, EnumSet.of(READY_FOR_DISPATCH),
            READY_FOR_DISPATCH, EnumSet.of(DISPATCHED, COMPLETED),
            DISPATCHED, EnumSet.of(COMPLETED));

    private static final Map<OrderStatus, Set<OrderStatus>> QUOTATION_MOVES = Map.of(
            SUBMITTED, EnumSet.of(AWAITING_CUSTOMER_ACCEPTANCE),
            UNDER_REVIEW, EnumSet.of(AWAITING_CUSTOMER_ACCEPTANCE),
            AWAITING_CUSTOMER_ACCEPTANCE, EnumSet.of(UNDER_REVIEW, CONFIRMED, DECLINED));

    private static final List<OrderStatus> STANDARD_PATH = List.of(CONFIRMED, PREPARING, READY_FOR_DISPATCH,
            DISPATCHED, COMPLETED);
    private static final List<OrderStatus> CUSTOM_PATH = List.of(SUBMITTED, UNDER_REVIEW,
            AWAITING_CUSTOMER_ACCEPTANCE, CONFIRMED, PREPARING, READY_FOR_DISPATCH, DISPATCHED, COMPLETED);

    private OrderLifecycleRules() {
    }

    public static boolean ownerMayMove(OrderType type, OrderStatus from, OrderStatus to) {
        if (type == OrderType.STANDARD && OrderStatus.UNCONFIRMED.contains(to)) {
            return false;
        }
        if (type == OrderType.STANDARD && to == DECLINED) {
            return false;
        }
        return OWNER_MOVES.getOrDefault(from, Set.of()).contains(to);
    }

    public static boolean quotationMayMove(OrderType type, OrderStatus from, OrderStatus to) {
        return type == OrderType.CUSTOM && QUOTATION_MOVES.getOrDefault(from, Set.of()).contains(to);
    }

    public static boolean mayCancel(OrderStatus from) {
        return !OrderStatus.CLOSED.contains(from) && from != DISPATCHED;
    }

    /** Owner targets offered in A04 (cancel has its own action). */
    public static List<OrderStatus> ownerTargets(OrderType type, OrderStatus from) {
        return OWNER_MOVES.getOrDefault(from, Set.of()).stream().filter(to -> ownerMayMove(type, from, to))
                .sorted().toList();
    }

    /** Ordered stages for progress indicators. */
    public static List<OrderStatus> path(OrderType type) {
        return type == OrderType.STANDARD ? STANDARD_PATH : CUSTOM_PATH;
    }
}
