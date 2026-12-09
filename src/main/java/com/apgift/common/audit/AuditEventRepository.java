package com.apgift.common.audit;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Internal; other modules write through {@link AuditLogService}. */
public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {

    Page<AuditEvent> findAllByOrderByOccurredAtDescIdDesc(Pageable pageable);

    Page<AuditEvent> findByActionOrderByOccurredAtDescIdDesc(String action, Pageable pageable);

    List<AuditEvent> findByActorUserIdOrderByIdAsc(Long actorUserId);

    List<AuditEvent> findByActionAndTargetIdOrderByIdAsc(String action, String targetId);
}
