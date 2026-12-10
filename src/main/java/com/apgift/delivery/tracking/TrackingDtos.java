package com.apgift.delivery.tracking;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Public tracking (C11). Responses are customer-safe: no address, no internal notes, no costs or amounts, no customer
 * contact details.
 */
public final class TrackingDtos {

    private TrackingDtos() {
    }

    public record LookupRequest(@NotBlank @Size(max = 30) String orderReference, @NotBlank @Size(max = 25) String phone) {
    }

    /** Same answer whether or not the details matched an order. */
    public record LookupResponse(UUID verificationId, Instant expiresAt, int codeLength, String deliveryChannel,
            String message) {
    }

    public record ConfirmRequest(@NotNull UUID verificationId, @NotBlank @Size(max = 10) String code) {
    }

    public record AccessResponse(String orderReference, String trackingToken, Instant expiresAt) {
    }

    public record TrackingItem(String title, int quantity) {
    }

    /** kind ORDER (main order status) or DELIVERY (delivery update). */
    public record TrackingEvent(String kind, String status, String label, String message, Instant at) {
    }

    public record CourierInfo(String name, String trackingReference, String trackingUrl, Instant handedOverAt) {
    }

    public record TrackingView(String orderReference, String orderType, LocalDate orderDate, List<TrackingItem> items,
            String orderStatus, String orderStatusLabel, String paymentStatus, String paymentMethod,
            String deliveryStatus, String deliveryStatusLabel, String deliveryArea, LocalDate requestedDeliveryDate,
            LocalDate scheduledDeliveryDate, CourierInfo courier, String latestUpdate, Instant deliveredAt,
            List<TrackingEvent> timeline, Instant accessExpiresAt) {
    }
}
