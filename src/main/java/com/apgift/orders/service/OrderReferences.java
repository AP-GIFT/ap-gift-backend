package com.apgift.orders.service;

import com.apgift.common.util.BusinessTime;
import com.apgift.orders.order.OrderRepository;
import org.springframework.stereotype.Component;

/** Public order references APG-{year}-{nnnnn} from a database sequence (unique, never reused). */
@Component
public class OrderReferences {

    private final OrderRepository orders;
    private final BusinessTime time;

    public OrderReferences(OrderRepository orders, BusinessTime time) {
        this.orders = orders;
        this.time = time;
    }

    public String next() {
        return "APG-%d-%05d".formatted(time.today().getYear(), orders.nextReferenceNumber());
    }

    public static String itemReference(String orderReference, int lineNumber) {
        return orderReference + "/" + lineNumber;
    }
}
