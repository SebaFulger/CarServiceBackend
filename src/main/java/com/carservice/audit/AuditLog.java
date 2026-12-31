package com.carservice.audit;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the log of who did what (ADR 0010). Only inside the transaction of the change itself, so that there is never
 * one without the other.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class AuditLog {

    private final AuditEntryRepository entries;
    private final Clock clock;

    AuditLog(AuditEntryRepository entries, Clock clock) {
        this.entries = entries;
        this.clock = clock;
    }

    /** For what changes no field that anyone could name, such as signing in. */
    public void record(UUID userId, AuditAction action, AuditSubject subject, UUID subjectId) {
        store(AuditActor.USER, userId, action, subject, subjectId, List.of(), null);
    }

    /** For what a job does and nobody has asked for just now. */
    public void recordBySystem(AuditAction action, AuditSubject subject, UUID subjectId) {
        store(AuditActor.SYSTEM, null, action, subject, subjectId, List.of(), null);
    }

    /** Says why, and that it was a platform admin, but not which one. The caller has opened the scope of the shop. */
    public void recordByPlatformAdmin(AuditAction action, AuditSubject subject, UUID subjectId, String reason) {
        store(AuditActor.PLATFORM_ADMIN, null, action, subject, subjectId, List.of(), reason);
    }

    /**
     * Logs which fields differ. If none does, nothing has happened, and nothing is logged.
     *
     * @param before null for something new
     * @param after null for something that is gone
     */
    public <T extends Record> void recordChange(
            UUID userId,
            AuditAction action,
            AuditSubject subject,
            UUID subjectId,
            @Nullable T before,
            @Nullable T after) {
        List<AuditChange> changes = AuditChange.between(before, after);
        if (!changes.isEmpty()) {
            store(AuditActor.USER, userId, action, subject, subjectId, changes, null);
        }
    }

    /** For what customers do with the link in a message. The subject is the customer. */
    public <T extends Record> void recordChangeByCustomer(UUID customerId, T before, T after) {
        List<AuditChange> changes = AuditChange.between(before, after);
        if (!changes.isEmpty()) {
            store(AuditActor.CUSTOMER, null, AuditAction.UPDATED, AuditSubject.CUSTOMER, customerId, changes, null);
        }
    }

    /**
     * For a change with a lower mileage that an owner has insisted on.
     *
     * @param before null for something new
     */
    public <T extends Record> void recordMileageOverride(
            UUID userId, AuditSubject subject, UUID subjectId, @Nullable T before, T after, String reason) {
        store(
                AuditActor.USER,
                userId,
                AuditAction.MILEAGE_OVERRIDDEN,
                subject,
                subjectId,
                AuditChange.between(before, after),
                reason);
    }

    /** @param userId only of a user */
    private void store(
            AuditActor actor,
            @Nullable UUID userId,
            AuditAction action,
            AuditSubject subject,
            UUID subjectId,
            List<AuditChange> changes,
            @Nullable String reason) {
        entries.save(new AuditEntry(clock.instant(), actor, userId, action, subject, subjectId, changes, reason));
    }
}
