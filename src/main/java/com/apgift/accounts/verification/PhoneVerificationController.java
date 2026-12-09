package com.apgift.accounts.verification;

import com.apgift.accounts.auth.dto.UserResponse;
import com.apgift.accounts.security.CurrentUser;
import com.apgift.accounts.verification.PhoneVerificationService.VerificationStatusResponse;
import com.apgift.common.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Signed-in user verifies their own registered phone number. */
@RestController
public class PhoneVerificationController {

    private final PhoneVerificationService verification;
    private final CurrentUser currentUser;

    public PhoneVerificationController(PhoneVerificationService verification, CurrentUser currentUser) {
        this.verification = verification;
        this.currentUser = currentUser;
    }

    @GetMapping(ApiPaths.V1 + "/me/phone-verification")
    public VerificationStatusResponse status() {
        return verification.status(currentUser.id());
    }

    @PostMapping(ApiPaths.V1 + "/me/phone-verification")
    public VerificationStatusResponse send() {
        return verification.send(currentUser.id());
    }

    @PostMapping(ApiPaths.V1 + "/me/phone-verification/confirm")
    public UserResponse confirm(@Valid @RequestBody ConfirmCodeRequest request) {
        return verification.confirm(currentUser.id(), request.code());
    }

    public record ConfirmCodeRequest(@NotBlank @Pattern(regexp = "^\\s*\\d{6}\\s*$", message = "must be 6 digits")
            String code) {
    }
}
