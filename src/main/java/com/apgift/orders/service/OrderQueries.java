package com.apgift.orders.service;

import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.response.PageResponse;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.finance.api.PaymentStatus;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.order.OrderRepository;
import com.apgift.orders.order.OrderStatus;
import com.apgift.orders.order.OrderType;
import com.apgift.orders.web.OrderDtos.OrderListItem;
import com.apgift.orders.web.OrderDtos.OrderView;
import com.apgift.orders.web.OrderDtos.OwnerOrderView;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Customer order history (C17) and owner search (A03). Customers only ever see their own orders. */
@Service
public class OrderQueries {

    private final OrderRepository orders;
    private final OrderViewAssembler views;
    private final PaymentObligationService payments;

    public OrderQueries(OrderRepository orders, OrderViewAssembler views, PaymentObligationService payments) {
        this.orders = orders;
        this.views = views;
        this.payments = payments;
    }

    /** Filters shared by the customer and owner lists. Null means "any". */
    public record Filter(String q, List<OrderStatus> statuses, OrderType type, String paymentStatus,
            LocalDate deliveryDate, LocalDate placedFrom, LocalDate placedTo) {
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderListItem> customerOrders(long customerId, Filter filter, int page, int size) {
        return search(filter, customerId, page, size);
    }

    @Transactional(readOnly = true)
    public OrderView customerOrder(long customerId, String reference) {
        // other customers' orders are reported as not found so nothing is revealed
        return views.customerView(orders.findByReferenceAndCustomerId(reference, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", reference)));
    }

    @Transactional(readOnly = true)
    public CustomerOrder customerOrderEntity(long customerId, String reference) {
        return orders.findByReferenceAndCustomerId(reference, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", reference));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderListItem> ownerOrders(Filter filter, int page, int size) {
        return search(filter, null, page, size);
    }

    @Transactional(readOnly = true)
    public OwnerOrderView ownerOrder(String reference) {
        return views.ownerView(orders.findByReference(reference)
                .orElseThrow(() -> new ResourceNotFoundException("Order", reference)));
    }

    private PageResponse<OrderListItem> search(Filter f, Long customerId, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        Set<Long> paymentIds = null;
        boolean notDue = false;
        if (f.paymentStatus() != null && !f.paymentStatus().isBlank()) {
            PaymentStatus ps;
            try {
                ps = PaymentStatus.valueOf(f.paymentStatus().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_STATUS", "Unknown payment status.");
            }
            if (ps == PaymentStatus.NOT_DUE) {
                notDue = true;
            } else {
                paymentIds = payments.orderIdsWithStatus(ps);
            }
        }
        Set<Long> ids = paymentIds;
        boolean onlyNotDue = notDue;
        Specification<CustomerOrder> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (customerId != null) {
                p.add(cb.equal(root.get("customerId"), customerId));
            }
            if (f.type() != null) {
                p.add(cb.equal(root.get("orderType"), f.type()));
            }
            if (f.statuses() != null && !f.statuses().isEmpty()) {
                p.add(root.get("status").in(f.statuses()));
            }
            if (f.q() != null && !f.q().isBlank()) {
                String like = "%" + f.q().trim().toLowerCase(Locale.ROOT).replace("%", "").replace("_", "") + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("reference")), like),
                        cb.like(cb.lower(root.get("customerName")), like),
                        cb.like(cb.lower(root.get("customerPhone")), like),
                        cb.like(cb.lower(root.get("recipientName")), like)));
            }
            if (ids != null) {
                p.add(ids.isEmpty() ? cb.disjunction() : root.get("id").in(ids));
            }
            if (onlyNotDue) {
                p.add(cb.isNull(root.get("confirmedAt")));
            }
            if (f.deliveryDate() != null) {
                p.add(cb.or(cb.equal(root.get("confirmedDeliveryDate"), f.deliveryDate()),
                        cb.and(cb.isNull(root.get("confirmedDeliveryDate")),
                                cb.equal(root.get("requestedDeliveryDate"), f.deliveryDate()))));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        Page<CustomerOrder> result = orders.findAll(spec, PageRequest.of(Math.max(page, 0), safeSize,
                Sort.by(Sort.Direction.DESC, "placedAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        List<OrderListItem> rows = views.listItems(result.getContent());
        return new PageResponse<>(rows, result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages());
    }

    /** Parses ?status=A,B and the A03 tab shortcuts. */
    public static List<OrderStatus> statuses(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<OrderStatus> list = new ArrayList<>();
        for (String s : value.split(",")) {
            try {
                list.add(OrderStatus.valueOf(s.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Unknown order status: " + s);
            }
        }
        return list;
    }

    public static OrderType type(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OrderType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ORDER_TYPE", "Unknown order type.");
        }
    }
}
