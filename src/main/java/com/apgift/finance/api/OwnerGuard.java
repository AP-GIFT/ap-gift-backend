package com.apgift.finance.api;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.Actor;
import com.apgift.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Defence in depth for money operations: even when a caller forgets the /admin route rule, only the signed-in OWNER
 * can verify, reject or record payments.
 */
public final class OwnerGuard {

    private OwnerGuard() {
    }

    public static Actor requireOwner() {
        Actor actor = AuditLogService.currentActor();
        if (actor.userId() == null || !"OWNER".equals(actor.role())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_ONLY", "Only the shop owner can verify payments.");
        }
        return actor;
    }
}
