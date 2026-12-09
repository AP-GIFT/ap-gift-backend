package com.apgift.accounts.session;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Internal to the accounts module. */
public interface AuthSessionRepository extends JpaRepository<AuthSession, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AuthSession> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AuthSession> findFirstByPreviousTokenHash(String previousTokenHash);

    Optional<AuthSession> findByPublicIdAndUserId(UUID publicId, Long userId);

    Optional<AuthSession> findByPublicId(UUID publicId);

    @Query("""
            select s from AuthSession s
            where s.userId = :userId and s.revokedAt is null
              and s.idleExpiresAt > :now and s.absoluteExpiresAt > :now
            order by s.lastUsedAt desc
            """)
    List<AuthSession> findActiveByUserId(@Param("userId") Long userId, @Param("now") Instant now);

    /** Used on every authenticated request by the access-token validator. */
    @Query("""
            select count(s) > 0 from AuthSession s, com.apgift.accounts.user.User u
            where s.publicId = :sessionId and s.userId = :userId and u.id = s.userId
              and s.revokedAt is null and s.idleExpiresAt > :now and s.absoluteExpiresAt > :now
              and u.status = com.apgift.accounts.user.AccountStatus.ACTIVE
            """)
    boolean isActiveForActiveUser(@Param("sessionId") UUID sessionId, @Param("userId") long userId,
            @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AuthSession s set s.revokedAt = :now, s.revokeReason = :reason
            where s.userId = :userId and s.revokedAt is null
            """)
    int revokeAllForUser(@Param("userId") Long userId, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AuthSession s set s.revokedAt = :now, s.revokeReason = :reason
            where s.userId = :userId and s.revokedAt is null and s.publicId <> :keepPublicId
            """)
    int revokeOthersForUser(@Param("userId") Long userId, @Param("keepPublicId") UUID keepPublicId,
            @Param("now") Instant now, @Param("reason") String reason);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedAt = :now, s.revokeReason = :reason where s.revokedAt is null")
    int revokeAll(@Param("now") Instant now, @Param("reason") String reason);
}
