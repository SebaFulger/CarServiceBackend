package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Turns.Turn;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.storage.FileStorage;
import com.carservice.tenancy.ShopToken;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

class SharedReportServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final Duration TURN_TIMEOUT = Duration.ofSeconds(5);
    private static final UUID SHOP = UUID.randomUUID();
    private static final ShopToken TOKEN = ShopToken.generate(SHOP);

    private final ReportReader reader = mock();
    private final ReportService reports = mock();
    private final Clock clock = mock();
    private final AtomicBoolean turnIsTaken = new AtomicBoolean();
    private final ByteArrayOutputStream page = new ByteArrayOutputStream();
    private final SharedReportService service = new SharedReportService(
            reader,
            reports,
            mock(FileStorage.class),
            new JsonMapper(),
            new DocumentProperties(
                    1, 1, 1, 1, Duration.ofMinutes(5), TURN_TIMEOUT, Duration.ofSeconds(2), DataSize.ofMegabytes(1)),
            clock);

    @BeforeEach
    void giveTurns() {
        when(clock.instant()).thenReturn(NOW);
        when(reports.takeTurn(SHOP)).then(call -> {
            turnIsTaken.set(true);
            return (Turn) () -> turnIsTaken.set(false);
        });
        when(reader.shared(any()))
                .thenReturn(new ReportForStrangers(Reports.history(null, Reports.job("Frâne")), NOW.plusSeconds(60)));
    }

    @Test
    void readsAndWritesAWholeHistoryInATurn() throws IOException {
        share(null);

        service.open(TOKEN.text(), () -> {
            assertThat(turnIsTaken).isTrue();
            return page;
        });

        assertThat(page.toString(StandardCharsets.UTF_8)).contains("Frâne");
        assertThat(turnIsTaken).isFalse();
    }

    @Test
    void readsNoHistoryWithoutATurn() {
        share(null);
        when(reports.takeTurn(SHOP)).thenThrow(ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, TURN_TIMEOUT));

        assertRefused(ErrorCode.RATE_LIMITED);

        verify(reader, never()).shared(any());
    }

    @Test
    void showsOneJobWithoutWaitingForATurn() throws IOException {
        share(UUID.randomUUID());
        when(reports.takeTurn(SHOP)).thenThrow(ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, TURN_TIMEOUT));

        service.open(TOKEN.text(), () -> page);

        assertThat(page.toString(StandardCharsets.UTF_8)).contains("Frâne");
    }

    /** Anyone can write the id of a shop into a token. */
    @Test
    void takesNoTurnForALinkThatDoesNotWork() {
        when(reader.workingLink(any())).thenThrow(new ApiException(ErrorCode.LINK_NOT_VALID));

        assertRefused(ErrorCode.LINK_NOT_VALID);
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.download(TOKEN.text(), null))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);

        verify(reports, never()).takeTurn(any());
        verify(reports, never()).draw(any(), any(), any());
    }

    @Test
    void givesTheTurnOfAStrangerWhoReadsTooSlowlyToSomeoneElse() {
        share(null);
        when(clock.instant()).thenReturn(NOW, NOW.plus(TURN_TIMEOUT).plusMillis(1));

        assertThatExceptionOfType(EOFException.class).isThrownBy(() -> service.open(TOKEN.text(), () -> page));

        assertThat(turnIsTaken).isFalse();
    }

    private void share(UUID serviceRecordId) {
        when(reader.workingLink(any()))
                .thenReturn(new ShareLinkDetails(UUID.randomUUID(), serviceRecordId, NOW.plusSeconds(60)));
    }

    private void assertRefused(ErrorCode code) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.open(TOKEN.text(), () -> {
                    throw new AssertionError("Opened");
                }))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
