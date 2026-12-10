package com.apgift.delivery.tracking;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TrackingVerificationRepository extends JpaRepository<TrackingVerification, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from TrackingVerification v where v.id = :id")
    Optional<TrackingVerification> lockById(UUID id);
}
