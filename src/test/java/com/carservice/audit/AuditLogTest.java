package com.carservice.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AuditLogTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final UUID ME = UUID.randomUUID();
    private static final UUID VEHICLE = UUID.randomUUID();

    private record Car(String brand) {}

    private final AuditEntryRepository entries = mock();
    private final AuditLog log = new AuditLog(entries, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void saysWhoChangedWhatAndWhen() {
        log.recordChange(ME, AuditAction.UPDATED, AuditSubject.VEHICLE, VEHICLE, new Car("Dacia"), new Car("Renault"));

        var stored = ArgumentCaptor.forClass(AuditEntry.class);
        verify(entries).save(stored.capture());
        AuditEntry entry = stored.getValue();
        assertThat(entry.getActorKind()).isEqualTo(AuditActor.USER);
        assertThat(entry.getUserId()).isEqualTo(ME);
        assertThat(entry.getOccurredAt()).isEqualTo(NOW);
        assertThat(entry.getSubject()).isEqualTo(VEHICLE);
        assertThat(entry.getChanges()).containsExactly(new AuditChange("brand", null, null));
    }

    @Test
    void keepsTheReasonOfAnOverride() {
        log.recordMileageOverride(
                ME, AuditSubject.VEHICLE, VEHICLE, new Car("Dacia"), new Car("Renault"), "Alt kilometraj la bord");

        var stored = ArgumentCaptor.forClass(AuditEntry.class);
        verify(entries).save(stored.capture());
        assertThat(stored.getValue().getAction()).isEqualTo(AuditAction.MILEAGE_OVERRIDDEN);
        assertThat(stored.getValue().getReason()).isEqualTo("Alt kilometraj la bord");
    }

    @Test
    void namesNobodyForWhatTheSystemDoes() {
        log.recordBySystem(AuditAction.ERASED, AuditSubject.CUSTOMER, VEHICLE);

        var stored = ArgumentCaptor.forClass(AuditEntry.class);
        verify(entries).save(stored.capture());
        assertThat(stored.getValue().getActorKind()).isEqualTo(AuditActor.SYSTEM);
        assertThat(stored.getValue().getUserId()).isNull();
        assertThat(stored.getValue().getChanges()).isEmpty();
    }

    @Test
    void logsNothingWhenNothingChanged() {
        log.recordChange(ME, AuditAction.UPDATED, AuditSubject.VEHICLE, VEHICLE, new Car("Dacia"), new Car("Dacia"));

        verify(entries, never()).save(any());
    }
}
