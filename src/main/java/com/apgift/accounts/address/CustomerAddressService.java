package com.apgift.accounts.address;

import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saved addresses. Every query is scoped to the signed-in customer's id, so another
 * customer's address id answers 404 exactly like an address that does not exist.
 */
@Service
public class CustomerAddressService implements CustomerAddressLookup {

    static final int MAX_ADDRESSES = 10;

    private final CustomerAddressRepository addresses;
    private final AuditLogService auditLog;

    public CustomerAddressService(CustomerAddressRepository addresses, AuditLogService auditLog) {
        this.addresses = addresses;
        this.auditLog = auditLog;
    }

    @Transactional(readOnly = true)
    public List<AddressResponse> list(long userId) {
        return addresses.findByUserIdOrderByDefaultAddressDescIdAsc(userId).stream().map(AddressResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public AddressResponse get(long userId, long addressId) {
        return AddressResponse.from(owned(userId, addressId));
    }

    @Transactional(readOnly = true)
    public long countForUser(long userId) {
        return addresses.countByUserId(userId);
    }

    public int maxAddresses() {
        return MAX_ADDRESSES;
    }

    @Transactional
    public AddressResponse create(long userId, AddressRequest request) {
        if (addresses.countByUserId(userId) >= MAX_ADDRESSES) {
            throw new BusinessRuleException("ADDRESS_LIMIT_REACHED",
                    "You can save up to " + MAX_ADDRESSES + " addresses. Remove one first.");
        }
        boolean first = addresses.countByUserId(userId) == 0;
        CustomerAddress address = new CustomerAddress(userId);
        address.apply(request, phone(request));
        boolean makeDefault = first || Boolean.TRUE.equals(request.makeDefault());
        if (makeDefault) {
            clearDefault(userId);
        }
        address.setDefault(makeDefault);
        address = addresses.saveAndFlush(address);
        auditLog.record("ADDRESS_CREATED", "customer_address", address.getId(), null);
        return AddressResponse.from(address);
    }

    @Transactional
    public AddressResponse update(long userId, long addressId, AddressRequest request) {
        CustomerAddress address = owned(userId, addressId);
        address.apply(request, phone(request));
        if (Boolean.TRUE.equals(request.makeDefault()) && !address.isDefaultAddress()) {
            clearDefault(userId);
            address.setDefault(true);
        }
        address = addresses.saveAndFlush(address);
        auditLog.record("ADDRESS_UPDATED", "customer_address", addressId, null);
        return AddressResponse.from(address);
    }

    @Transactional
    public AddressResponse makeDefault(long userId, long addressId) {
        CustomerAddress address = owned(userId, addressId);
        if (!address.isDefaultAddress()) {
            clearDefault(userId);
            address.setDefault(true);
            address = addresses.saveAndFlush(address);
        }
        return AddressResponse.from(address);
    }

    /** Deleting the default address promotes the oldest remaining one. */
    @Transactional
    public void delete(long userId, long addressId) {
        CustomerAddress address = owned(userId, addressId);
        boolean wasDefault = address.isDefaultAddress();
        addresses.delete(address);
        addresses.flush();
        if (wasDefault) {
            addresses.findByUserIdOrderByDefaultAddressDescIdAsc(userId).stream().findFirst()
                    .ifPresent(next -> next.setDefault(true));
        }
        auditLog.record("ADDRESS_DELETED", "customer_address", addressId, Map.of());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AddressSnapshot> findOwnedAddress(long customerUserId, long addressId) {
        return addresses.findByIdAndUserId(addressId, customerUserId).map(CustomerAddressService::snapshot);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AddressSnapshot> findDefaultAddress(long customerUserId) {
        return addresses.findFirstByUserIdAndDefaultAddressTrue(customerUserId)
                .map(CustomerAddressService::snapshot);
    }

    private void clearDefault(long userId) {
        addresses.findFirstByUserIdAndDefaultAddressTrue(userId).ifPresent(current -> {
            current.setDefault(false);
            addresses.saveAndFlush(current);
        });
    }

    private CustomerAddress owned(long userId, long addressId) {
        return addresses.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ADDRESS_NOT_FOUND",
                        "Address not found."));
    }

    private static String phone(AddressRequest request) {
        String phone = ContactNormalizer.phone(request.recipientPhone());
        if (phone == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE", "Enter a valid Sri Lankan phone number.");
        }
        return phone;
    }

    private static AddressSnapshot snapshot(CustomerAddress a) {
        return new AddressSnapshot(a.getId(), a.getRecipientName(), a.getRecipientPhone(), a.getAddressLine1(),
                a.getAddressLine2(), a.getCity(), a.getDistrict(), a.getPostalCode(), a.getDeliveryNotes());
    }
}
