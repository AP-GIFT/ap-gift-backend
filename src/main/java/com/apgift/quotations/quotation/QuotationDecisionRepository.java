package com.apgift.quotations.quotation;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuotationDecisionRepository extends JpaRepository<QuotationDecision, Long> {

    Optional<QuotationDecision> findByQuotationId(Long quotationId);

    List<QuotationDecision> findByQuotationIdIn(Collection<Long> quotationIds);
}
