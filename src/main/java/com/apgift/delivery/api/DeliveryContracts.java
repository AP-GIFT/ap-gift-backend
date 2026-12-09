package com.apgift.delivery.api;

import com.apgift.delivery.calendar.DayStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Records exchanged through {@link DeliveryValidationService}. Money is BigDecimal (JSON string), LKR. */
public final class DeliveryContracts {

    private DeliveryContracts() {
    }

    /**
     * What a caller wants to deliver, where and when.
     *
     * @param areaId               owner-approved delivery area chosen by the customer (preferred), or null
     * @param district             address district, used only when {@code areaId} is null (e.g. a saved address)
     * @param town                 address town/city, optional, used with {@code district}
     * @param date                 requested or confirmed delivery date (Asia/Colombo business date)
     * @param variantIds           catalog variant ids being delivered (cart and order lines)
     * @param productIds           catalog product ids (e.g. a quotation for a made-to-order product)
     * @param extraPreparationDays extra working days the caller needs (e.g. an outsourced job's lead time), 0 if none
     */
    public record DeliveryCheck(Long areaId, String district, String town, LocalDate date, List<Long> variantIds,
            List<Long> productIds, int extraPreparationDays) {

        public DeliveryCheck {
            variantIds = variantIds == null ? List.of() : List.copyOf(variantIds);
            productIds = productIds == null ? List.of() : List.copyOf(productIds);
            extraPreparationDays = Math.max(0, extraPreparationDays);
        }

        public static DeliveryCheck forArea(long areaId, LocalDate date, List<Long> variantIds) {
            return new DeliveryCheck(areaId, null, null, date, variantIds, List.of(), 0);
        }
    }

    /** Which date contract was validated. Requested and confirmed dates are stored separately by Modules 4 and 5. */
    public enum DateKind {
        /** Chosen by the customer at checkout or in a custom request: every rule including lead time applies. */
        REQUESTED,
        /** Set by the owner (order confirmation or quotation): closures apply, the customer lead time does not. */
        CONFIRMED
    }

    public record AreaView(long id, String name, String district, String town, BigDecimal deliveryCharge,
            String currency, boolean cakeDeliveryAllowed, int extraLeadWorkingDays, boolean active,
            boolean devFixture) {
    }

    /** A product whose preparation time or category affects delivery. */
    public record PreparationNote(long productId, String productName, int preparationDays, boolean nearbyOnly) {
    }

    /**
     * Result of a successful validation. Copy {@code area}, {@code deliveryCharge} and {@code date} into the order or
     * quotation snapshot; later settings changes never alter saved orders.
     */
    public record DeliveryQuote(DateKind kind, LocalDate date, LocalDate earliestDate, int requiredWorkingDays,
            AreaView area, BigDecimal deliveryCharge, String currency, List<PreparationNote> preparation,
            boolean nearbyOnlyItems) {
    }

    /** Requested and confirmed dates are separate fields; confirmedDate stays null until the owner confirms. */
    public record DeliveryDates(LocalDate requestedDate, LocalDate confirmedDate) {
    }

    /** Status of one calendar date for the given lead time. */
    public record DayAvailability(LocalDate date, DayStatus status, String reason) {
        public boolean available() {
            return status == DayStatus.AVAILABLE;
        }
    }
}
