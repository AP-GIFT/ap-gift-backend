package com.apgift.accounts.address;

import java.util.Optional;

/**
 * Public interface for other modules (checkout in Module 4, delivery in Module 8). Returns
 * an address only when it belongs to the given customer, as an immutable snapshot that the
 * caller copies into its own records.
 */
public interface CustomerAddressLookup {

    Optional<AddressSnapshot> findOwnedAddress(long customerUserId, long addressId);

    Optional<AddressSnapshot> findDefaultAddress(long customerUserId);

    record AddressSnapshot(long addressId, String recipientName, String recipientPhone, String addressLine1,
            String addressLine2, String city, String district, String postalCode, String deliveryNotes) {
    }
}
