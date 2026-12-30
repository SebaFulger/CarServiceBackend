package com.carservice.audit;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Answers from the log how something was before, so that nobody has to store it a second time. */
@Component
public class AuditHistory {

    private static final Set<AuditAction> CHANGES = Set.of(AuditAction.UPDATED, AuditAction.DELETED);

    private final AuditEntryRepository entries;

    AuditHistory(AuditEntryRepository entries) {
        this.entries = entries;
    }

    /**
     * @param field one whose values the log keeps, see {@link AuditField}
     * @return what these actions did to the field, in the order in which it happened
     */
    @Transactional(readOnly = true)
    public List<PastChange> findChangesOf(AuditSubject subject, Set<AuditAction> actions, String field, Instant since) {
        return entries.findActions(subject, actions, since).stream()
                .flatMap(entry -> entry.getChanges().stream()
                        .filter(change -> change.field().equals(field))
                        .map(change -> new PastChange(
                                entry.getSubject(), change.before(), change.after(), entry.getOccurredAt())))
                .toList();
    }

    /**
     * @param field one whose values the log keeps, see {@link AuditField}
     * @return the ids of all that had this value and have lost it since then, or are gone with it
     */
    @Transactional(readOnly = true)
    public Set<UUID> findThoseThatLost(AuditSubject subject, String field, String value, Instant since) {
        return entries.findActions(subject, CHANGES, since).stream()
                .filter(entry -> entry.getChanges().stream()
                        .anyMatch(change -> change.field().equals(field) && value.equals(change.before())))
                .map(AuditEntry::getSubject)
                .collect(Collectors.toSet());
    }
}
