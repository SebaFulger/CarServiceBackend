package com.carservice.audit;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/** One line of the log. The database refuses to change or delete it. */
@Entity
@Immutable
@Table(name = "audit_log")
class AuditEntry extends TenantOwnedEntity {

    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    private AuditActor actorKind;

    private UUID userId;

    @Enumerated(EnumType.STRING)
    private AuditAction action;

    @Enumerated(EnumType.STRING)
    private AuditSubject subjectType;

    private UUID subject;

    @JdbcTypeCode(SqlTypes.JSON)
    private List<AuditChange> changes;

    private String reason;

    protected AuditEntry() {}

    /** @param userId null for the system */
    AuditEntry(
            Instant occurredAt,
            @Nullable UUID userId,
            AuditAction action,
            AuditSubject subjectType,
            UUID subject,
            List<AuditChange> changes,
            @Nullable String reason) {
        this.occurredAt = occurredAt;
        this.actorKind = userId == null ? AuditActor.SYSTEM : AuditActor.USER;
        this.userId = userId;
        this.action = action;
        this.subjectType = subjectType;
        this.subject = subject;
        this.changes = changes;
        this.reason = reason;
    }

    Instant getOccurredAt() {
        return occurredAt;
    }

    AuditActor getActorKind() {
        return actorKind;
    }

    @Nullable
    UUID getUserId() {
        return userId;
    }

    AuditAction getAction() {
        return action;
    }

    AuditSubject getSubjectType() {
        return subjectType;
    }

    UUID getSubject() {
        return subject;
    }

    List<AuditChange> getChanges() {
        return changes;
    }

    @Nullable
    String getReason() {
        return reason;
    }
}
