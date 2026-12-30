package com.carservice.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditHistoryTest {

    private static final Instant SINCE = Instant.parse("2026-11-30T12:00:00Z");

    private final AuditEntryRepository entries = mock();
    private final AuditHistory history = new AuditHistory(entries);

    @Test
    void findsWhateverHadTheValueBeforeAndNothingElse() {
        UUID demoted = UUID.randomUUID();
        when(entries.findActions(AuditSubject.USER, Set.of(AuditAction.UPDATED, AuditAction.DELETED), SINCE))
                .thenReturn(List.of(
                        entry(demoted, new AuditChange("role", "OWNER", "MECHANIC")),
                        entry(demoted, new AuditChange("role", "OWNER", null)),
                        entry(UUID.randomUUID(), new AuditChange("role", "MECHANIC", "OWNER")),
                        entry(UUID.randomUUID(), new AuditChange("fullName", null, null)),
                        entry(UUID.randomUUID(), new AuditChange("status", "OWNER", null))));

        assertThat(history.findThoseThatLost(AuditSubject.USER, "role", "OWNER", SINCE))
                .containsExactly(demoted);
    }

    @Test
    void saysWhatHappenedToOneFieldAndWhen() {
        UUID car = UUID.randomUUID();
        Set<AuditAction> actions = Set.of(AuditAction.CUSTOMER_CHANGED);
        when(entries.findActions(AuditSubject.VEHICLE, actions, SINCE))
                .thenReturn(List.of(
                        entry(car, new AuditChange("customerId", null, "ana")),
                        entry(car, new AuditChange("licensePlate", null, null)),
                        entry(car, new AuditChange("customerId", "ana", "dan"))));

        assertThat(history.findChangesOf(AuditSubject.VEHICLE, actions, "customerId", SINCE))
                .containsExactly(new PastChange(car, null, "ana", SINCE), new PastChange(car, "ana", "dan", SINCE));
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
