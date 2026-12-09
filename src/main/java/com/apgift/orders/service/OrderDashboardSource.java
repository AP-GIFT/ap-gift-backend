package com.apgift.orders.service;

import com.apgift.catalog.dashboard.DashboardData.OrderSummary;
import com.apgift.catalog.dashboard.DashboardData.RecentOrder;
import com.apgift.catalog.dashboard.DashboardSources;
import com.apgift.common.util.BusinessTime;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.order.OrderRepository;
import com.apgift.orders.web.OrderDtos.OrderListItem;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Feeds the Module 2 owner dashboard (A02) with real order counts and recent orders. */
@Component
public class OrderDashboardSource implements DashboardSources.Orders {

    private final OrderRepository orders;
    private final OrderViewAssembler views;
    private final BusinessTime time;

    public OrderDashboardSource(OrderRepository orders, OrderViewAssembler views, BusinessTime time) {
        this.orders = orders;
        this.views = views;
        this.time = time;
    }

    @Override
    @Transactional(readOnly = true)
    public OrderSummary summary(LocalDate from, LocalDate to, int recentLimit) {
        var zone = time.zone();
        long inRange = orders.countByPlacedAtGreaterThanEqualAndPlacedAtLessThan(from.atStartOfDay(zone).toInstant(),
                to.plusDays(1).atStartOfDay(zone).toInstant());
        List<CustomerOrder> recent = orders.findByOrderByPlacedAtDesc(PageRequest.of(0, Math.max(1, recentLimit)));
        List<RecentOrder> rows = views.listItems(recent).stream().map(OrderDashboardSource::row).toList();
        return new OrderSummary(orders.count(), inRange, rows);
    }

    private static RecentOrder row(OrderListItem i) {
        return new RecentOrder(i.reference(), i.customerName(), i.orderType(), i.itemSummary(), i.total(),
                i.status(), i.paymentStatus(), i.placedAt());
    }
}
