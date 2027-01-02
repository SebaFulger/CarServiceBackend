package com.carservice.audit;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Answers from the log how something was before, so that nobody has to store it a second time. */
@Component
public class AuditHistory {

    private final AuditEntryRepository entries;

    AuditHistory(AuditEntryRepository entries) {
        this.entries = entries;
    }

    /**
     * The database looks through the log, because a shop can write any number of entries.
     *
     * @param field one whose values the log keeps, see {@link AuditField}
     * @return the ids of all that had this value and have lost it since then, or are gone with it
     */
    @Transactional(readOnly = true)
    public Set<UUID> findThoseThatLost(AuditSubject subject, String field, String value, Instant since) {
        return entries.findSubjectsThatLost(subject, field, value, since);
    }
}
