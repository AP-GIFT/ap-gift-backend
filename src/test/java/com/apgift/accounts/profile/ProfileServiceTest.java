package com.apgift.accounts.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.apgift.accounts.address.CustomerAddressService;
import com.apgift.accounts.session.AuthSession;
import com.apgift.accounts.session.AuthSessionService;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.common.audit.AuditLogService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

/** Unit tests for customer profile updates and account overview summaries. */
class ProfileServiceTest {

    @Test
    void buildsAccountSummaryWithSavedAddressAndSessionCounts() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuditLogService auditLog = mock(AuditLogService.class);
        CustomerAddressService addresses = mock(CustomerAddressService.class);
        AuthSessionService sessions = mock(AuthSessionService.class);

        User customer = new User("Amaya Silva", "amaya@example.com", "+94771234567", "encoded", UserRole.CUSTOMER);
        Instant joined = Instant.parse("2026-12-01T10:00:00Z");
        ReflectionTestUtils.setField(customer, "id", 11L);
        ReflectionTestUtils.setField(customer, "createdAt", joined);
        customer.markPhoneVerified();

        when(users.findById(11L)).thenReturn(Optional.of(customer));
        when(addresses.countForUser(11L)).thenReturn(3L);
        when(addresses.maxAddresses()).thenReturn(10);
        when(sessions.activeSessions(11L)).thenReturn(List.of(mock(AuthSession.class), mock(AuthSession.class)));

        ProfileService service = new ProfileService(users, encoder, auditLog, addresses, sessions);
        AccountSummaryResponse summary = service.summary(11L);

        assertThat(summary.memberSince()).isEqualTo(joined);
        assertThat(summary.phoneVerified()).isTrue();
        assertThat(summary.savedAddressCount()).isEqualTo(3L);
        assertThat(summary.maxAddresses()).isEqualTo(10);
        assertThat(summary.activeSessionCount()).isEqualTo(2);
    }
}
