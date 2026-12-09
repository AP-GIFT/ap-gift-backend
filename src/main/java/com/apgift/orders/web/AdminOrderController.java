package com.apgift.orders.web;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import com.apgift.orders.api.OrderLifecycleService;
import com.apgift.orders.order.ActorType;
import com.apgift.orders.order.OrderNote;
import com.apgift.orders.service.OrderQueries;
import com.apgift.orders.service.OrderQueries.Filter;
import com.apgift.orders.web.OrderDtos.CancelRequest;
import com.apgift.orders.web.OrderDtos.NoteRequest;
import com.apgift.orders.web.OrderDtos.NoteView;
import com.apgift.orders.web.OrderDtos.OrderListItem;
import com.apgift.orders.web.OrderDtos.OwnerOrderView;
import com.apgift.orders.web.OrderDtos.StatusChangeRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Owner order management (A03, A04). /admin/** is OWNER-only in SecurityConfig. */
@RestController
@RequestMapping(ApiPaths.ADMIN + "/orders")
public class AdminOrderController {

    private final CurrentUser currentUser;
    private final OrderQueries queries;
    private final OrderLifecycleService lifecycle;

    public AdminOrderController(CurrentUser currentUser, OrderQueries queries, OrderLifecycleService lifecycle) {
        this.currentUser = currentUser;
        this.queries = queries;
        this.lifecycle = lifecycle;
    }

    @GetMapping
    public PageResponse<OrderListItem> list(@RequestParam(required = false) String q,
            @RequestParam(required = false) String status, @RequestParam(required = false) String type,
            @RequestParam(required = false) String paymentStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate deliveryDate,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return queries.ownerOrders(new Filter(q, OrderQueries.statuses(status), OrderQueries.type(type),
                paymentStatus, deliveryDate, null, null), page, size);
    }

    @GetMapping("/{reference}")
    public OwnerOrderView get(@PathVariable String reference) {
        return queries.ownerOrder(reference);
    }

    @PatchMapping("/{reference}/status")
    public OwnerOrderView changeStatus(@PathVariable String reference,
            @Valid @RequestBody StatusChangeRequest request) {
        lifecycle.ownerTransition(reference, request.status(), request.note(), request.version(), currentUser.id());
        return queries.ownerOrder(reference);
    }

    @PostMapping("/{reference}/notes")
    public ResponseEntity<NoteView> addNote(@PathVariable String reference, @Valid @RequestBody NoteRequest request) {
        OrderNote note = lifecycle.addNote(reference, request.note(), currentUser.id());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new NoteView(note.getId(), note.getNote(), note.getCreatedAt()));
    }

    @PostMapping("/{reference}/cancel")
    public OwnerOrderView cancel(@PathVariable String reference, @Valid @RequestBody CancelRequest request) {
        lifecycle.cancel(reference, request.reason(), request.version(), ActorType.OWNER, currentUser.id());
        return queries.ownerOrder(reference);
    }
}
