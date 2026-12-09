package com.apgift.accounts.verification;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PhoneVerificationChallengeRepository extends JpaRepository<PhoneVerificationChallenge, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from PhoneVerificationChallenge c
            where c.userId = :userId and c.consumedAt is null and c.invalidatedAt is null
            order by c.createdAt desc
            """)
    List<PhoneVerificationChallenge> findOpenForUpdate(@Param("userId") Long userId);

    Optional<PhoneVerificationChallenge> findFirstByUserIdOrderByCreatedAtDesc(Long userId);

    long countByUserIdAndCreatedAtAfter(Long userId, Instant after);

    long countByPhoneAndCreatedAtAfter(String phone, Instant after);
}
