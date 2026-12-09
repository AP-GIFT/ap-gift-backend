package com.apgift.accounts.address;

import java.time.Instant;

public record AddressResponse(Long id, String label, String recipientName, String recipientPhone,
        String addressLine1, String addressLine2, String city, String district, String postalCode,
        String deliveryNotes, boolean isDefault, Instant updatedAt) {

    static AddressResponse from(CustomerAddress a) {
        return new AddressResponse(a.getId(), a.getLabel(), a.getRecipientName(), a.getRecipientPhone(),
                a.getAddressLine1(), a.getAddressLine2(), a.getCity(), a.getDistrict(), a.getPostalCode(),
                a.getDeliveryNotes(), a.isDefaultAddress(), a.getUpdatedAt());
    }
}
