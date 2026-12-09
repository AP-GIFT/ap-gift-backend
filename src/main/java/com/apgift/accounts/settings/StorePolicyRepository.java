package com.apgift.accounts.settings;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface StorePolicyRepository extends JpaRepository<StorePolicy, Long> {

    List<StorePolicy> findAllByOrderByCategoryAscDisplayOrderAscIdAsc();

    List<StorePolicy> findByPublishedTrueOrderByCategoryAscDisplayOrderAscIdAsc();

    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, Long id);
}
