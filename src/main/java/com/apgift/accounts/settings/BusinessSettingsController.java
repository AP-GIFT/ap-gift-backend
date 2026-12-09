package com.apgift.accounts.settings;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.accounts.settings.SettingsDtos.BusinessProfileRequest;
import com.apgift.accounts.settings.SettingsDtos.BusinessProfileResponse;
import com.apgift.accounts.settings.SettingsDtos.PolicyRequest;
import com.apgift.accounts.settings.SettingsDtos.PolicyResponse;
import com.apgift.accounts.settings.SettingsDtos.PublicBusinessInfo;
import com.apgift.common.web.ApiPaths;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Public business information and the owner's General Settings and Store Policies.
 * Delivery settings (Module 8) and payment settings (Module 7) are owned by those modules.
 */
@RestController
public class BusinessSettingsController {

    private static final String ADMIN = ApiPaths.ADMIN + "/settings";

    private final BusinessSettingsService service;
    private final CurrentUser currentUser;

    public BusinessSettingsController(BusinessSettingsService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    /** Public: business profile plus published FAQ and policies. */
    @GetMapping(ApiPaths.V1 + "/business")
    public ResponseEntity<PublicBusinessInfo> publicInfo() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(1)).cachePublic())
                .body(service.publicInfo());
    }

    @GetMapping(ADMIN + "/business")
    public BusinessProfileResponse profile() {
        return service.profile();
    }

    @PutMapping(ADMIN + "/business")
    public BusinessProfileResponse update(@Valid @RequestBody BusinessProfileRequest request) {
        return service.updateProfile(request);
    }

    @PostMapping(value = ADMIN + "/business/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BusinessProfileResponse uploadLogo(@RequestPart("file") MultipartFile file) {
        return service.replaceLogo(file, currentUser.id());
    }

    @DeleteMapping(ADMIN + "/business/logo")
    public BusinessProfileResponse removeLogo() {
        return service.removeLogo();
    }

    @GetMapping(ADMIN + "/policies")
    public List<PolicyResponse> policies() {
        return service.allPolicies();
    }

    @PostMapping(ADMIN + "/policies")
    public ResponseEntity<PolicyResponse> create(@Valid @RequestBody PolicyRequest request) {
        PolicyResponse created = service.createPolicy(request);
        return ResponseEntity.created(URI.create(ADMIN + "/policies/" + created.id())).body(created);
    }

    @PutMapping(ADMIN + "/policies/{id}")
    public PolicyResponse update(@PathVariable long id, @Valid @RequestBody PolicyRequest request) {
        return service.updatePolicy(id, request);
    }

    @DeleteMapping(ADMIN + "/policies/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        service.deletePolicy(id);
        return ResponseEntity.noContent().build();
    }
}
