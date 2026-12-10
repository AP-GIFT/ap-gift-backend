package com.apgift.quotations.provider;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.quotations.job.OutsourcedJobRepository;
import com.apgift.quotations.provider.ProviderDtos.ProviderRequest;
import com.apgift.quotations.provider.ProviderDtos.ProviderView;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owner-managed service providers (A09 "Manage Providers"). No provider accounts or portal exist. */
@Service
public class ServiceProviderService {

    private final ServiceProviderRepository providers;
    private final OutsourcedJobRepository jobs;
    private final AuditLogService audit;

    public ServiceProviderService(ServiceProviderRepository providers, OutsourcedJobRepository jobs,
            AuditLogService audit) {
        this.providers = providers;
        this.jobs = jobs;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<ProviderView> list(String q, ServiceType type, Boolean active) {
        String pattern = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        return providers.search(pattern, type, active).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public ProviderView get(long id) {
        return view(require(id));
    }

    @Transactional
    public ProviderView create(ProviderRequest r) {
        String name = r.name().trim();
        if (providers.existsByNameIgnoreCase(name)) {
            throw new ConflictException("PROVIDER_NAME_TAKEN", "A service provider with this name already exists.");
        }
        ServiceProvider p = new ServiceProvider(name, r.serviceType());
        apply(p, r, name);
        providers.saveAndFlush(p);
        audit.record("SERVICE_PROVIDER_CREATED", "SERVICE_PROVIDER", p.getId(), Map.of("name", name));
        return view(p);
    }

    @Transactional
    public ProviderView update(long id, ProviderRequest r) {
        ServiceProvider p = require(id);
        if (r.version() != null && r.version() != p.getVersion()) {
            throw new ConflictException("STALE_DATA", "This provider was changed by someone else. Reload and try again.");
        }
        String name = r.name().trim();
        if (providers.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new ConflictException("PROVIDER_NAME_TAKEN", "A service provider with this name already exists.");
        }
        apply(p, r, name);
        providers.saveAndFlush(p);
        audit.record("SERVICE_PROVIDER_UPDATED", "SERVICE_PROVIDER", p.getId(),
                Map.of("name", name, "active", p.isActive()));
        return view(p);
    }

    public ServiceProvider require(long id) {
        return providers.findById(id).orElseThrow(() -> new ResourceNotFoundException("Service provider", id));
    }

    private static void apply(ServiceProvider p, ProviderRequest r, String name) {
        p.update(name, r.serviceType(), blank(r.contactPerson()), blank(r.phone()), blank(r.email()),
                blank(r.address()), r.defaultLeadDays() == null ? 0 : r.defaultLeadDays(), blank(r.notes()),
                r.active() == null || r.active());
    }

    private ProviderView view(ServiceProvider p) {
        return new ProviderView(p.getId(), p.getName(), p.getServiceType().name(), p.getContactPerson(),
                p.getPhone(), p.getEmail(), p.getAddress(), p.getDefaultLeadDays(), p.getNotes(), p.isActive(),
                jobs.countOpenForProvider(p.getId()), p.getUpdatedAt(), p.getVersion());
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
