package com.apgift.accounts.auth;

import com.apgift.accounts.auth.AuthService.AuthResult;
import com.apgift.accounts.auth.dto.AuthCapabilitiesResponse;
import com.apgift.accounts.auth.dto.AuthResponse;
import com.apgift.accounts.auth.dto.LoginRequest;
import com.apgift.accounts.auth.dto.RegisterRequest;
import com.apgift.accounts.messaging.EmailSender;
import com.apgift.accounts.messaging.SmsSender;
import com.apgift.accounts.security.SecurityProperties;
import com.apgift.accounts.verification.PhoneVerificationService;
import com.apgift.common.web.ApiPaths;
import com.apgift.common.web.ClientInfo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-in endpoints. Register, login and refresh return a short-lived access token in the
 * body (keep it in memory only) and set the refresh token as an HttpOnly cookie that
 * JavaScript cannot read. Refresh and logout use that cookie and require the
 * {@value RefreshCookies#CSRF_HEADER} header.
 */
@RestController
public class AuthController {

    private final AuthService authService;
    private final RefreshCookies refreshCookies;
    private final SmsSender smsSender;
    private final EmailSender emailSender;
    private final SecurityProperties securityProperties;

    public AuthController(AuthService authService, RefreshCookies refreshCookies, SmsSender smsSender,
            EmailSender emailSender, SecurityProperties securityProperties) {
        this.authService = authService;
        this.refreshCookies = refreshCookies;
        this.smsSender = smsSender;
        this.emailSender = emailSender;
        this.securityProperties = securityProperties;
    }

    /** Public. Always creates a CUSTOMER account and signs it in. */
    @PostMapping(ApiPaths.V1 + "/auth/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request,
            HttpServletRequest http, HttpServletResponse response) {
        AuthResult result = authService.register(request, ClientInfo.from(http));
        refreshCookies.write(response, result.refreshToken());
        return ResponseEntity.created(URI.create(ApiPaths.V1 + "/me")).cacheControl(CacheControl.noStore())
                .body(result.body());
    }

    /** Public. Customers and the owner sign in here with email or mobile number. */
    @PostMapping(ApiPaths.V1 + "/auth/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http,
            HttpServletResponse response) {
        AuthResult result = authService.login(request, ClientInfo.from(http));
        refreshCookies.write(response, result.refreshToken());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result.body());
    }

    /** Cookie-authenticated. Rotates the refresh token and returns a new access token. */
    @PostMapping(ApiPaths.V1 + "/auth/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest http, HttpServletResponse response) {
        refreshCookies.assertSameSiteRequest(http);
        try {
            AuthResult result = authService.refresh(refreshCookies.read(http), ClientInfo.from(http));
            refreshCookies.write(response, result.refreshToken());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result.body());
        } catch (com.apgift.common.exception.ApiException ex) {
            if ("SESSION_EXPIRED".equals(ex.getCode())) {
                refreshCookies.clear(response);
            }
            throw ex;
        }
    }

    /** Cookie-authenticated. Ends this browser's session server-side and clears the cookie. */
    @PostMapping(ApiPaths.V1 + "/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest http, HttpServletResponse response) {
        refreshCookies.assertSameSiteRequest(http);
        authService.logout(refreshCookies.read(http), ClientInfo.from(http));
        refreshCookies.clear(response);
        return ResponseEntity.noContent().build();
    }

    /** Public. Which recovery and verification channels are configured. */
    @GetMapping(ApiPaths.V1 + "/auth/capabilities")
    public AuthCapabilitiesResponse capabilities() {
        return new AuthCapabilitiesResponse(smsSender.available(), smsSender.channel().name(),
                emailSender.available(), emailSender.channel().name(),
                securityProperties.jwt().expiration().toSeconds(), PhoneVerificationService.CODE_LENGTH);
    }
}
