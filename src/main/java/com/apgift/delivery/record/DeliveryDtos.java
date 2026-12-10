package com.apgift.delivery.record;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Owner delivery management (A11) requests and views. Money is a JSON string. */
public final class DeliveryDtos {

    private DeliveryDtos() {
    }

    public record CreateDeliveryRequest(@NotBlank @Size(max = 30) String orderReference) {
    }

    public record ScheduleRequest(@NotNull LocalDate confirmedDate, @Size(max = 300) String customerMessage,
            @Size(max = 500) String internalNote, Long version) {
    }

    public record CourierAssignmentRequest(@NotNull Long courierId, @Size(max = 80) String trackingReference,
            @Size(max = 500) String internalNote, Long version) {
    }

    /** occurredAt: when it happened (for example the handoff time); defaults to now, never in the future. */
    public record StatusRequest(@NotBlank String status, @Size(max = 300) String customerMessage,
            @Size(max = 500) String internalNote, Instant occurredAt, Long version) {
    }

    public record UpdateRequest(@Size(max = 300) String customerMessage, @Size(max = 500) String internalNote) {
    }

    /** reason is required when a recorded cost is changed. */
    public record CostRequest(@NotNull BigDecimal amount, @Size(max = 300) String reason, Long version) {
    }

    /** One row of the A11 table: an order that needs delivery, with its delivery record when one exists. */
    public record DeliveryRow(String orderReference, String orderType, String orderStatus, String recipientName,
            String deliveryArea, String district, LocalDate requestedDate, LocalDate confirmedDate,
            String deliveryStatus, String deliveryStatusLabel, boolean recordCreated, Long courierId,
            String courierName, String trackingReference, Instant handedOverAt, boolean courierCostRecorded,
            Long version) {
    }

    public record DeliveryCounts(long upcoming, long readyForDispatch, long withCourier, long issues,
            long notScheduled) {
    }

    public record DeliveryList(DeliveryCounts counts, List<DeliveryRow> rows) {
    }

    public record EventView(long id, String type, String fromStatus, String toStatus, String customerMessage,
            String internalNote, boolean customerVisible, Instant occurredAt) {
    }

    /** Owner detail: includes delivery address and private courier cost (never sent to customers). */
    public record DeliveryDetail(DeliveryRow row, String recipientPhone, String addressText,
            BigDecimal deliveryCharge, BigDecimal courierCost, Instant courierCostRecordedAt, String currency,
            String latestCustomerMessage, String internalNote, List<String> allowedStatuses, List<EventView> events) {
    }
}
