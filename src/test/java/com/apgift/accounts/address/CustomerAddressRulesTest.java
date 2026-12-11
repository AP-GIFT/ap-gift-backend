package com.apgift.accounts.address;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

/** Unit tests for Sri Lankan district canonicalization and customer address rules. */
class CustomerAddressRulesTest {

    @Test
    void canonicalizesKnownSriLankanDistrictsCaseInsensitively() {
        assertThat(SriLankaDistricts.ALL).hasSize(25);
        assertThat(SriLankaDistricts.canonicalize("colombo")).isEqualTo("Colombo");
        assertThat(SriLankaDistricts.canonicalize("  NUWARA   ELIYA  ")).isEqualTo("Nuwara Eliya");
        assertThat(SriLankaDistricts.canonicalize("kurunegala")).isEqualTo("Kurunegala");
        assertThat(SriLankaDistricts.isKnown("nuwara   eliya")).isTrue();
        assertThat(SriLankaDistricts.isKnown("UnknownDistrict")).isFalse();
    }

    @Test
    void preservesCustomDistrictNamesAfterTrimmingWhitespace() {
        assertThat(SriLankaDistricts.canonicalize("  Custom   Zone  ")).isEqualTo("Custom Zone");
        assertThat(SriLankaDistricts.canonicalize(null)).isNull();
    }

    @Test
    void normalizesAddressFieldsWhenApplied() {
        CustomerAddress address = new CustomerAddress(7L);
        AddressRequest request = new AddressRequest(
                "  Home   Office ",
                "  Amaya   Silva ",
                "0771234567",
                "  12   Sample  Lane ",
                "   ",
                "  Maho  ",
                "  nuwara   eliya ",
                " 60600 ",
                "  Near the clock tower  ",
                true);

        address.apply(request, "+94771234567");

        assertThat(address.getLabel()).isEqualTo("Home Office");
        assertThat(address.getRecipientName()).isEqualTo("Amaya Silva");
        assertThat(address.getAddressLine1()).isEqualTo("12 Sample Lane");
        assertThat(address.getAddressLine2()).isNull();
        assertThat(address.getCity()).isEqualTo("Maho");
        assertThat(address.getDistrict()).isEqualTo("Nuwara Eliya");
        assertThat(address.getPostalCode()).isEqualTo("60600");
        assertThat(address.getDeliveryNotes()).isEqualTo("Near the clock tower");
    }

    @Test
    void rejectsNewAddressWhenCustomerReachesMaximumLimit() {
        CustomerAddressRepository repository = mock(CustomerAddressRepository.class);
        AuditLogService auditLog = mock(AuditLogService.class);
        when(repository.countByUserId(15L)).thenReturn((long) CustomerAddressService.MAX_ADDRESSES);

        CustomerAddressService service = new CustomerAddressService(repository, auditLog);
        AddressRequest request = new AddressRequest(
                "Home", "Amaya Silva", "0771234567", "12 Sample Lane", null, "Maho", "Kurunegala", "60600", null,
                false);

        assertThatThrownBy(() -> service.create(15L, request))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("up to 10 addresses");
    }

    @Test
    void firstSavedAddressAutomaticallyBecomesDefault() {
        CustomerAddressRepository repository = mock(CustomerAddressRepository.class);
        AuditLogService auditLog = mock(AuditLogService.class);
        when(repository.countByUserId(15L)).thenReturn(0L);
        when(repository.saveAndFlush(any(CustomerAddress.class))).thenAnswer(inv -> inv.getArgument(0));

        CustomerAddressService service = new CustomerAddressService(repository, auditLog);
        AddressRequest request = new AddressRequest(
                "Home", "Amaya Silva", "0771234567", "12 Sample Lane", null, "Maho", "kurunegala", "60600", null,
                false);

        AddressResponse created = service.create(15L, request);

        assertThat(created.isDefault()).isTrue();
        assertThat(created.district()).isEqualTo("Kurunegala");
        assertThat(created.recipientPhone()).isEqualTo("+94771234567");
    }
}
