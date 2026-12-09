package com.apgift.accounts.auth;

import com.apgift.accounts.auth.dto.AuthResponse;
import com.apgift.accounts.auth.dto.LoginRequest;
import com.apgift.accounts.auth.dto.RegisterRequest;
import com.apgift.accounts.auth.dto.UserResponse;
import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.web.ApiPaths;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    private final AuthService authService;
    private final CurrentUser currentUser;

    public AuthController(AuthService authService, CurrentUser currentUser) {
        this.authService = authService;
        this.currentUser = currentUser;
    }

    /** Public. Always creates a CUSTOMER account and signs it in. */
    @PostMapping(ApiPaths.V1 + "/auth/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return ResponseEntity.created(URI.create(ApiPaths.V1 + "/me")).body(response);
    }

    /** Public. Customers and the owner sign in here. */
    @PostMapping(ApiPaths.V1 + "/auth/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /** Any signed-in user: their own account, identified only by the verified token. */
    @GetMapping(ApiPaths.V1 + "/me")
    public UserResponse me() {
        return authService.currentUser(currentUser.id());
    }
}
