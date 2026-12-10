package com.apgift.delivery.courier;

import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owner-managed courier services (A14 Delivery Settings). No courier API is called; updates are manual. */
@Service
public class CourierService {

    private final CourierRepository couriers;
    private final AuditLogService audit;

    public CourierService(CourierRepository couriers, AuditLogService audit) {
        this.couriers = couriers;
        this.audit = audit;
    }

    public record CourierRequest(@NotBlank @Size(max = 80) String name, @Size(max = 20) String contactPhone,
            @Size(max = 300) String trackingUrl, @Size(max = 300) String notes, Boolean active) {
    }

    /** trackingUrl may contain {reference}, replaced by the courier tracking reference for customers. */
    public record CourierView(long id, String name, String contactPhone, String trackingUrl, String notes,
            boolean active, long version) {

        static CourierView of(Courier c) {
            return new CourierView(c.getId(), c.getName(), c.getContactPhone(), c.getTrackingUrl(), c.getNotes(),
                    c.isActive(), c.getVersion());
        }
    }

    @Transactional(readOnly = true)
    public List<CourierView> list() {
        return couriers.findAllByOrderByActiveDescNameAsc().stream().map(CourierView::of).toList();
    }

    @Transactional
    public CourierView create(CourierRequest r) {
        Courier c = new Courier(r.name().trim());
        apply(c, r);
        couriers.saveAndFlush(c);
        audit.record("COURIER_CREATED", "COURIER", c.getId(), Map.of("name", c.getName()));
        return CourierView.of(c);
    }

    @Transactional
    public CourierView update(long id, CourierRequest r) {
        Courier c = require(id);
        apply(c, r);
        couriers.saveAndFlush(c);
        audit.record("COURIER_UPDATED", "COURIER", c.getId(), Map.of("name", c.getName(), "active", c.isActive()));
        return CourierView.of(c);
    }

    public Courier require(long id) {
        return couriers.findById(id).orElseThrow(() -> new ResourceNotFoundException("Courier", id));
    }

    private void apply(Courier c, CourierRequest r) {
        String name = r.name().trim();
        couriers.findByNameIgnoreCase(name).filter(other -> !other.getId().equals(c.getId())).ifPresent(other -> {
            throw new ConflictException("COURIER_EXISTS", "A courier with this name already exists.");
        });
        String phone = blank(r.contactPhone()) ? null : ContactNormalizer.phone(r.contactPhone());
        if (!blank(r.contactPhone()) && phone == null) {
            throw new BusinessRuleException("INVALID_PHONE", "Enter a valid Sri Lankan phone number.");
        }
        String url = blank(r.trackingUrl()) ? null : r.trackingUrl().trim();
        if (url != null && !url.startsWith("https://")) {
            throw new BusinessRuleException("INVALID_TRACKING_URL", "The tracking link must start with https://.");
        }
        c.update(name, phone, url, blank(r.notes()) ? null : r.notes().trim(), r.active() == null || r.active());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
