package com.apgift.personalization.bulk;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BulkInquiryRepository extends JpaRepository<BulkInquiry, Long> {

    Optional<BulkInquiry> findByPublicId(UUID publicId);

    @Query("""
            select b from BulkInquiry b where (b.cartId = :cartId and b.status = com.apgift.personalization.bulk.BulkInquiry.Status.DRAFT)
            or (:customerId is not null and b.customerUserId = :customerId) order by b.updatedAt desc
            """)
    List<BulkInquiry> findVisible(@Param("cartId") Long cartId, @Param("customerId") Long customerId);

    List<BulkInquiry> findByCustomerUserIdOrderByUpdatedAtDesc(Long customerId);

    Page<BulkInquiry> findByStatus(BulkInquiry.Status status, Pageable pageable);

    long countByCartIdAndStatus(Long cartId, BulkInquiry.Status status);

    @Query(value = "select nextval('bulk_inquiry_reference_seq')", nativeQuery = true)
    long nextReferenceNumber();
}
