package com.apgift.accounts.address;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.web.ApiPaths;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Customer self-service: saved delivery addresses. */
@RestController
@PreAuthorize("hasRole('CUSTOMER')")
public class CustomerAddressController {

    private static final String BASE = ApiPaths.V1 + "/me/addresses";

    private final CustomerAddressService service;
    private final CurrentUser currentUser;

    public CustomerAddressController(CustomerAddressService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @GetMapping(BASE)
    public List<AddressResponse> list() {
        return service.list(currentUser.id());
    }

    @GetMapping(BASE + "/options")
    public AddressOptionsResponse options() {
        return new AddressOptionsResponse(service.maxAddresses(), SriLankaDistricts.ALL);
    }

    @GetMapping(BASE + "/{id}")
    public AddressResponse get(@PathVariable long id) {
        return service.get(currentUser.id(), id);
    }

    @PostMapping(BASE)
    public ResponseEntity<AddressResponse> create(@Valid @RequestBody AddressRequest request) {
        AddressResponse created = service.create(currentUser.id(), request);
        return ResponseEntity.created(URI.create(BASE + "/" + created.id())).body(created);
    }

    @PutMapping(BASE + "/{id}")
    public AddressResponse update(@PathVariable long id, @Valid @RequestBody AddressRequest request) {
        return service.update(currentUser.id(), id, request);
    }

    @PostMapping(BASE + "/{id}/default")
    public AddressResponse makeDefault(@PathVariable long id) {
        return service.makeDefault(currentUser.id(), id);
    }

    @DeleteMapping(BASE + "/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        service.delete(currentUser.id(), id);
        return ResponseEntity.noContent().build();
    }
}
