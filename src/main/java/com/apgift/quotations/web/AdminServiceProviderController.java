package com.apgift.quotations.web;

import com.apgift.common.web.ApiPaths;
import com.apgift.quotations.provider.ProviderDtos.ProviderRequest;
import com.apgift.quotations.provider.ProviderDtos.ProviderView;
import com.apgift.quotations.provider.ServiceProviderService;
import com.apgift.quotations.provider.ServiceType;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Service provider management (A09 "Manage Providers"). Owner only; providers have no accounts. */
@RestController
@RequestMapping(ApiPaths.ADMIN + "/service-providers")
public class AdminServiceProviderController {

    private final ServiceProviderService providers;

    public AdminServiceProviderController(ServiceProviderService providers) {
        this.providers = providers;
    }

    @GetMapping
    public List<ProviderView> list(@RequestParam(required = false) String q,
            @RequestParam(required = false) ServiceType type, @RequestParam(required = false) Boolean active) {
        return providers.list(q, type, active);
    }

    @GetMapping("/{id}")
    public ProviderView get(@PathVariable long id) {
        return providers.get(id);
    }

    @PostMapping
    public ResponseEntity<ProviderView> create(@Valid @RequestBody ProviderRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(providers.create(request));
    }

    @PatchMapping("/{id}")
    public ProviderView update(@PathVariable long id, @Valid @RequestBody ProviderRequest request) {
        return providers.update(id, request);
    }
}
