package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class ExportServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);

    private final ExportReader reader = mock();
    private final CustomerExportReader customers = mock();
    private final Clock clock = mock();
    private final ByteArrayOutputStream file = new ByteArrayOutputStream();
    private final ExportService service = new ExportService(
            reader,
            customers,
            new DocumentTexts(),
            new DocumentProperties(
                    1,
                    1,
                    1,
                    1,
                    Duration.ofMinutes(5),
                    Duration.ofMillis(10),
                    Duration.ofSeconds(2),
                    DataSize.ofMegabytes(1)),
            clock);

    @Test
    void writesAllRowsInTheirOrderAndSomeAtATime() throws IOException {
        List<UUID> ids = Stream.generate(UUID::randomUUID).limit(1001).toList();
        UUID deletedMeanwhile = ids.get(700);
        when(clock.instant()).thenReturn(NOW);
        when(reader.startCustomers(ME)).thenReturn(new ExportStart(ids, Language.RO, ZONE));
        when(reader.readCustomers(any())).then(call -> {
            List<UUID> wanted = call.getArgument(0);
            assertThat(wanted).hasSizeLessThanOrEqualTo(500);
            return wanted.stream()
                    .filter(id -> !id.equals(deletedMeanwhile))
                    .map(ExportServiceTest::customer)
                    .sorted(Collections.reverseOrder((one, other) -> one.id().compareTo(other.id())))
                    .toList();
        });

        service.customers(ME, null, () -> file);

        List<String> lines = file.toString(StandardCharsets.UTF_8).lines().toList();
        assertThat(lines.getFirst()).startsWith("\uFEFF\"Nume\";\"Telefon\";\"Email\"");
        assertThat(lines.subList(1, lines.size()))
                .extracting(line -> line.substring(1, 37))
                .containsExactlyElementsOf(ids.stream()
                        .filter(id -> !id.equals(deletedMeanwhile))
                        .map(UUID::toString)
                        .toList());
        assertThat(lines.get(1)).endsWith("2026-12-30;");
    }

    /** Nobody can take back what is out, so nothing leaves without an entry. And whoever is refused holds up nobody. */
    @Test
    void logsTheExportOfACustomerBeforeItLeavesAndEndsItsTurn() {
        UUID customer = UUID.randomUUID();
        CustomerExportResponse export = mock();
        when(customers.read(ME.shopId(), customer))
                .thenThrow(new ApiException(ErrorCode.CUSTOMER_NOT_FOUND))
                .thenReturn(export);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.customer(ME, customer))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);
        verify(customers, never()).log(any(), any());

        assertThat(service.customer(ME, customer)).isSameAs(export);
        verify(customers).log(ME, customer);
    }

    @Test
    void writesTheHeadOfAnEmptyFileInTheLanguageThatWasAskedFor() throws IOException {
        when(clock.instant()).thenReturn(NOW);
        when(reader.startVehicles(ME)).thenReturn(new ExportStart(List.of(), Language.RO, ZONE));

        service.vehicles(ME, Language.EN, () -> file);

        assertThat(file.toString(StandardCharsets.UTF_8))
                .contains("License plate")
                .hasLineCount(1);
    }

    /** Once the file is open, the client could no longer be told. */
    @Test
    void opensNoFileForAnExportThatIsRefused() {
        when(clock.instant()).thenReturn(NOW);
        when(reader.startServiceRecords(ME, null, null)).thenThrow(new ApiException(ErrorCode.EXPORT_TOO_LARGE));

        for (int i = 0; i < 2; i++) {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> service.serviceRecords(ME, null, null, null, () -> {
                        throw new AssertionError("Opened");
                    }))
                    .extracting(ApiException::code)
                    .isEqualTo(ErrorCode.EXPORT_TOO_LARGE);
        }
    }

    /** It would hold a thread, and the turn of somebody else, for as long as it likes. */
    @Test
    void cutsOffAClientThatReadsForMinutes() {
        List<UUID> ids = Stream.generate(UUID::randomUUID).limit(501).toList();
        when(clock.instant()).thenReturn(NOW, NOW.plus(Duration.ofMinutes(5)).plusMillis(1));
        when(reader.startCustomers(ME)).thenReturn(new ExportStart(ids, Language.RO, ZONE));
        when(reader.readCustomers(any())).thenReturn(List.of());

        assertThatExceptionOfType(EOFException.class).isThrownBy(() -> service.customers(ME, null, () -> file));
    }

    @Test
    void refusesASecondExportWhileTheFirstIsRead() throws IOException {
        when(clock.instant()).thenReturn(NOW);
        when(reader.startCustomers(ME)).thenReturn(new ExportStart(List.of(), Language.RO, ZONE));

        service.customers(ME, null, () -> {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> service.customers(ME, null, () -> file))
                    .extracting(ApiException::code)
                    .isEqualTo(ErrorCode.RATE_LIMITED);
            return file;
        });
    }

    /** Named by their ids. Created late in the evening in UTC, which is the next day in Romania. */
    private static CustomerRow customer(UUID id) {
        return new CustomerRow(
                id,
                id.toString(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.parse("2026-12-29T23:00:00Z"),
                null);
    }
}
