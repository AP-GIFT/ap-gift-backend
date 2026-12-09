package com.apgift.accounts.password;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.web.ApiPaths;
import com.apgift.common.web.ClientInfo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PasswordController {

    private final PasswordService passwordService;
    private final CurrentUser currentUser;

    public PasswordController(PasswordService passwordService, CurrentUser currentUser) {
        this.passwordService = passwordService;
        this.currentUser = currentUser;
    }

    /** Signed in. Requires the current password; signs out the user's other sessions. */
    @PostMapping(ApiPaths.V1 + "/me/password")
    public ResponseEntity<Void> change(@Valid @RequestBody ChangePasswordRequest request) {
        passwordService.change(currentUser.id(), currentUser.sessionId(), request.currentPassword(),
                request.newPassword());
        return ResponseEntity.noContent().build();
    }

    /** Public. Same answer whether or not the account exists. */
    @PostMapping(ApiPaths.V1 + "/auth/password/forgot")
    public ResponseEntity<Map<String, String>> forgot(@Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest http) {
        passwordService.forgot(request.identifier(), ClientInfo.from(http));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("message",
                "If an account matches, we have sent password reset instructions to its email address."));
    }

    /** Public. Uses the one-time token from the email link. */
    @PostMapping(ApiPaths.V1 + "/auth/password/reset")
    public ResponseEntity<Void> reset(@Valid @RequestBody ResetPasswordRequest request, HttpServletRequest http) {
        passwordService.reset(request.token(), request.newPassword(), ClientInfo.from(http));
        return ResponseEntity.noContent().build();
    }

    public record ChangePasswordRequest(@NotBlank @Size(max = 200) String currentPassword,
            @NotBlank @Size(max = 200) String newPassword) {

        @Override
        public String toString() {
            return "ChangePasswordRequest[***]";
        }
    }

    public record ForgotPasswordRequest(@NotBlank @Size(max = 254) String identifier) {
    }

    public record ResetPasswordRequest(@NotBlank @Size(max = 200) String token,
            @NotBlank @Size(max = 200) String newPassword) {

        @Override
        public String toString() {
            return "ResetPasswordRequest[***]";
        }
    }
}
