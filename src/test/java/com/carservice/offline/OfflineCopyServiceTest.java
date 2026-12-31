package com.carservice.offline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.appointment.AppointmentService;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.jobtemplate.JobTemplateService;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OfflineCopyServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.READ_ONLY);

    private final OfflineCopyReader reader = mock();
    private final JobTemplateService templates = mock();
    private final AppointmentService appointments = mock();
    private final Clock clock = mock();
    private final ByteArrayOutputStream copy = new ByteArrayOutputStream();
    private final OfflineCopyService service = new OfflineCopyService(
            reader,
            templates,
            appointments,
            new JsonMapper(),
            new OfflineProperties(1, 1, Duration.ofMinutes(2), Duration.ofMillis(10)),
            clock);

    @BeforeEach
    void startTheClock() {
        when(clock.instant()).thenReturn(NOW);
    }

    @Test
    void readsOnlySomeRowsAtATime() throws IOException {
        List<Integer> parts = new ArrayList<>();
        when(reader.start(ME.shopId())).thenReturn(new OfflineCopyStart(true, ids(401), ids(51), ids(26), ids(201)));
        when(reader.readVehicles(any())).then(call -> count(parts, call.getArgument(0)));
        when(reader.readServiceRecords(any())).then(call -> count(parts, call.getArgument(0)));
        when(templates.read(any())).then(call -> count(parts, call.getArgument(0)));
        when(appointments.read(eq(ME.shopId()), any())).then(call -> count(parts, call.getArgument(1)));

        service.write(ME, () -> copy);

        assertThat(parts).containsExactly(200, 200, 1, 25, 25, 1, 25, 1, 200, 1);
        assertThat(copy).hasToString("""
                {"complete":true,"vehicles":[],"serviceRecords":[],"jobTemplates":[],"appointments":[]}""");
    }

    /** It would hold a thread for as long as it likes. */
    @Test
    void cutsOffAPhoneThatReadsForMinutes() {
        when(clock.instant()).thenReturn(NOW, NOW.plus(Duration.ofMinutes(2)).plusMillis(1));
        when(reader.start(ME.shopId()))
                .thenReturn(new OfflineCopyStart(true, List.of(), List.of(), List.of(), List.of()));

        assertThatExceptionOfType(EOFException.class).isThrownBy(() -> service.write(ME, () -> copy));
    }

    @Test
    void tellsAPhoneToComeBackWhileOthersRead() throws IOException {
        when(reader.start(ME.shopId()))
                .thenReturn(new OfflineCopyStart(true, List.of(), List.of(), List.of(), List.of()));

        service.write(ME, () -> {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> service.write(ME, () -> copy))
                    .extracting(ApiException::code)
                    .isEqualTo(ErrorCode.RATE_LIMITED);
            return copy;
        });
        service.write(ME, () -> copy);
    }

    private static List<Object> count(List<Integer> parts, List<UUID> ids) {
        parts.add(ids.size());
        return List.of();
    }

    private static List<UUID> ids(int howMany) {
        return Stream.generate(UUID::randomUUID).limit(howMany).toList();
    }
}
