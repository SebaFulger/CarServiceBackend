package com.carservice.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditHistoryTest {

    private static final Instant SINCE = Instant.parse("2026-11-30T12:00:00Z");

    private final AuditEntryRepository entries = mock();
    private final AuditHistory history = new AuditHistory(entries);

    @Test
    void findsWhateverHadTheValueBeforeAndNothingElse() {
        UUID demoted = UUID.randomUUID();
        when(entries.findChanges(AuditSubject.USER, SINCE))
                .thenReturn(List.of(
                        entry(demoted, new AuditChange("role", "OWNER", "MECHANIC")),
                        entry(demoted, new AuditChange("role", "OWNER", null)),
                        entry(UUID.randomUUID(), new AuditChange("role", "MECHANIC", "OWNER")),
                        entry(UUID.randomUUID(), new AuditChange("fullName", null, null)),
                        entry(UUID.randomUUID(), new AuditChange("status", "OWNER", null))));

        assertThat(history.findThoseThatLost(AuditSubject.USER, "role", "OWNER", SINCE))
                .containsExactly(demoted);
    }

    private static AuditEntry entry(UUID subject, AuditChange change) {
        return new AuditEntry(
                SINCE,
                AuditActor.USER,
                UUID.randomUUID(),
                AuditAction.UPDATED,
                AuditSubject.USER,
                subject,
                List.of(change),
                null);
    }
}
