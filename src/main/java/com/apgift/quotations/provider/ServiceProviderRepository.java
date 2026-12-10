package com.apgift.quotations.provider;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ServiceProviderRepository extends JpaRepository<ServiceProvider, Long> {

    @Query("select p from ServiceProvider p where (:active is null or p.active = :active) "
            + "and (:type is null or p.serviceType = :type) "
            + "and (:q is null or lower(p.name) like :q or lower(coalesce(p.contactPerson, '')) like :q) "
            + "order by p.active desc, lower(p.name)")
    List<ServiceProvider> search(String q, ServiceType type, Boolean active);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
