package com.carservice.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record AuditEntryResponse(
        UUID id,
        Instant occurredAt,
        AuditActor actor,
        @Nullable Person user,
        AuditAction action,
        AuditSubject subject,
        UUID subjectId,
        List<AuditChange> changes,
        @Nullable String reason) {

    static AuditEntryResponse from(AuditEntry entry, @Nullable Person user) {
        return new AuditEntryResponse(
                entry.getId(),
                entry.getOccurredAt(),
                entry.getActorKind(),
                user,
                entry.getAction(),
                entry.getSubjectType(),
                entry.getSubject(),
                entry.getChanges(),
                entry.getReason());
    }

    record Person(UUID id, String fullName) {}
}
