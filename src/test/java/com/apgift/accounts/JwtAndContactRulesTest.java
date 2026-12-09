package com.apgift.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.apgift.accounts.security.JwtConfig;
import com.apgift.accounts.security.JwtService;
import com.apgift.accounts.security.SecurityProperties;
import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRole;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.test.util.ReflectionTestUtils;

/** Unit tests without Spring or a database: token issue/verify rules and contact normalization. */
class JwtAndContactRulesTest {

    private static final String SECRET = UUID.randomUUID() + "-" + UUID.randomUUID();

    private final JwtConfig config = new JwtConfig();

    private SecurityProperties props(String secret, String issuer) {
        return new SecurityProperties(new SecurityProperties.Jwt(secret, Duration.ofMinutes(60), issuer), null);
    }

    private JwtService service(SecurityProperties props, Clock clock) {
        SecretKey key = new SecretKeySpec(props.jwt().secret().getBytes(), "HmacSHA256");
        JwtEncoder encoder = ReflectionTestUtils.invokeMethod(config, "jwtEncoder", key);
        return new JwtService(encoder, props, clock);
    }

    private JwtDecoder decoder(SecurityProperties props) {
        SecretKey key = ReflectionTestUtils.invokeMethod(config, "jwtSigningKey", props);
        // Without a database the session check is absent; integration tests cover it.
        var noSessionCheck = new org.springframework.beans.factory.support.StaticListableBeanFactory()
                .getBeanProvider(com.apgift.accounts.security.AccessTokenSessionValidator.class);
        return ReflectionTestUtils.invokeMethod(config, "jwtDecoder", key, props, noSessionCheck);
    }

    private static User customer() {
        User user = new User("Test Customer", "c@example.com", "+94771234567", "hash", UserRole.CUSTOMER);
        ReflectionTestUtils.setField(user, "id", 42L);
        return user;
    }

    @Test
    void issuedTokenCarriesSubjectRoleAndExpiry() {
        SecurityProperties props = props(SECRET, "ap-gift-backend");
        JwtService.IssuedToken token = service(props, Clock.systemUTC()).issue(customer());

        var jwt = decoder(props).decode(token.value());
        assertThat(jwt.getSubject()).isEqualTo("42");
        assertThat(jwt.getClaimAsString("role")).isEqualTo("CUSTOMER");
        assertThat(token.expiresInSeconds()).isEqualTo(3600);
        assertThat(jwt.getClaims()).doesNotContainKey("password");
    }

    @Test
    void expiredTokenIsRejected() {
        SecurityProperties props = props(SECRET, "ap-gift-backend");
        Clock twoHoursAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC);
        String token = service(props, twoHoursAgo).issue(customer()).value();

        assertThatThrownBy(() -> decoder(props).decode(token))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        String token = service(props(SECRET, "ap-gift-backend"), Clock.systemUTC()).issue(customer()).value();
        SecurityProperties other = props(UUID.randomUUID() + "-" + UUID.randomUUID(), "ap-gift-backend");

        assertThatThrownBy(() -> decoder(other).decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() {
        String token = service(props(SECRET, "someone-else"), Clock.systemUTC()).issue(customer()).value();

        assertThatThrownBy(() -> decoder(props(SECRET, "ap-gift-backend")).decode(token))
                .isInstanceOf(JwtValidationException.class);
    }

    @Test
    void missingOrShortSecretStopsStartup() {
        assertThatThrownBy(() -> decoder(props(null, null))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> decoder(props("too-short", null))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void normalizesEmailAndSriLankanPhoneNumbers() {
        assertThat(ContactNormalizer.email("  Nimal.Perera@Example.COM ")).isEqualTo("nimal.perera@example.com");
        assertThat(ContactNormalizer.phone("0771234567")).isEqualTo("+94771234567");
        assertThat(ContactNormalizer.phone("+94 77 123 4567")).isEqualTo("+94771234567");
        assertThat(ContactNormalizer.phone("94771234567")).isEqualTo("+94771234567");
        assertThat(ContactNormalizer.phone("077-123-4567")).isEqualTo("+94771234567");
        assertThat(ContactNormalizer.phone("12345")).isNull();
        assertThat(ContactNormalizer.phone("0071234567")).isNull();
    }
}
