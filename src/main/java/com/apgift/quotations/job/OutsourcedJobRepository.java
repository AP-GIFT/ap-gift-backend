package com.apgift.quotations.job;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OutsourcedJobRepository extends JpaRepository<OutsourcedJob, Long> {

    @Query(value = "select nextval('job_reference_seq')", nativeQuery = true)
    long nextReferenceNumber();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from OutsourcedJob j where j.id = :id")
    Optional<OutsourcedJob> lockById(Long id);

    List<OutsourcedJob> findAllByOrderByDueDateAscIdAsc();

    List<OutsourcedJob> findByOrderIdOrderByIdAsc(Long orderId);

    List<OutsourcedJob> findByOrderIdInOrderByIdAsc(java.util.Collection<Long> orderIds);

    List<OutsourcedJob> findByStatusIn(List<JobStatus> statuses);

    List<OutsourcedJob> findByActualCostRecordedAtGreaterThanEqualAndActualCostRecordedAtLessThan(Instant from,
            Instant to);

    @Query("select count(j) from OutsourcedJob j where j.providerId = :providerId "
            + "and j.status in (com.apgift.quotations.job.JobStatus.PENDING, "
            + "com.apgift.quotations.job.JobStatus.IN_PROGRESS)")
    long countOpenForProvider(Long providerId);
}
