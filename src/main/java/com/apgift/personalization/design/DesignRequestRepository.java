package com.apgift.personalization.design;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DesignRequestRepository extends JpaRepository<DesignRequest, Long> {

    Optional<DesignRequest> findByPublicId(UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from DesignRequest d where d.publicId = :publicId")
    Optional<DesignRequest> lockByPublicId(@Param("publicId") UUID publicId);

    Optional<DesignRequest> findBySubjectTypeAndSubjectReference(String subjectType, String subjectReference);

    List<DesignRequest> findBySubjectTypeAndSubjectReferenceIn(String subjectType,
            java.util.Collection<String> subjectReferences);

    List<DesignRequest> findByCustomerUserIdOrderByUpdatedAtDesc(Long customerUserId);

    Page<DesignRequest> findByStatus(DesignStatus status, Pageable pageable);

    long countByStatus(DesignStatus status);
}
