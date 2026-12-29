package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.jobtemplate.WorkLineKind;
import com.carservice.servicerecord.ServiceRecordStatus;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.data.domain.Limit;

class ReportReaderTest {

    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID CAR = UUID.randomUUID();
    private static final Report.Owner OF_TODAY = new Report.Owner("Dan Rus", null);
    private static final Report.Owner OF_THEN = new Report.Owner("Ana Pop", null);

    private final ReportRepository reports = mock();
    private final ShopRepository shops = mock();
    // Half past midnight in Romania, and still the day before in UTC.
    private final ReportReader reader =
            new ReportReader(reports, shops, Clock.fixed(Instant.parse("2026-12-29T22:30:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void storeACar() {
        var shop = new Shop(SHOP, "Atelier Nord", Language.RO);
        when(shops.findById(SHOP)).thenReturn(Optional.of(shop));
        when(reports.findCar(CAR)).thenReturn(Optional.of(Reports.car()));
        when(reports.findOwner(CAR)).thenReturn(Optional.of(OF_TODAY));
    }

    @Test
    void givesEachJobItsOwnLinesAndNamesTheOwnerOfToday() {
        ReportJob oil = job(ServiceRecordStatus.DONE);
        ReportJob brakes = job(ServiceRecordStatus.INVOICED);
        ReportJob look = job(ServiceRecordStatus.DONE);
        when(reports.findFinishedJobs(eq(CAR), any())).thenReturn(List.of(oil, brakes, look));
        when(reports.findLines(List.of(oil.id(), brakes.id(), look.id())))
                .thenReturn(List.of(line(brakes, "Plăcuțe"), line(brakes, "Discuri"), line(oil, "Ulei")));

        Report history = reader.history(SHOP, CAR);

        assertThat(history.jobs())
                .extracting(job ->
                        job.lines().stream().map(line -> line.description()).toList())
                .containsExactly(List.of("Ulei"), List.of("Plăcuțe", "Discuri"), List.of());
        assertThat(history.jobs()).allMatch(Report.Job::finished);
        assertThat(history.owner()).isEqualTo(OF_TODAY);
        assertThat(history.madeOn()).isEqualTo("2026-12-30");
        assertThat(history.olderLeftOut()).isFalse();
    }

    @Test
    void saysWhenThereAreMoreThanFiveHundredJobs() {
        List<ReportJob> jobs =
                Stream.generate(() -> job(ServiceRecordStatus.DONE)).limit(501).toList();
        when(reports.findFinishedJobs(CAR, Limit.of(501))).thenReturn(jobs);

        Report history = reader.history(SHOP, CAR);

        assertThat(history.jobs()).hasSize(500);
        assertThat(history.olderLeftOut()).isTrue();
    }

    @Test
    void namesTheOwnerFromThenAndSaysThatAJobIsNotFinished() {
        ReportJob job = job(ServiceRecordStatus.IN_PROGRESS);
        when(reports.findJob(job.id())).thenReturn(Optional.of(job));
        when(reports.findOwnerAt(job.id())).thenReturn(Optional.of(OF_THEN));

        Report report = reader.job(SHOP, job.id());

        assertThat(report.title()).isEqualTo(DocumentText.JOB_REPORT);
        assertThat(report.owner()).isEqualTo(OF_THEN);
        assertThat(report.jobs()).singleElement().matches(only -> !only.finished());
    }

    @Test
    void refusesWhatIsNotThere() {
        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, () -> reader.history(SHOP, UUID.randomUUID()));
        assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> reader.job(SHOP, UUID.randomUUID()));
    }

    private static ReportJob job(ServiceRecordStatus status) {
        return new ReportJob(
                UUID.randomUUID(), CAR, LocalDate.of(2026, 1, 15), 1000, "Vlad", "Work", status, null, BigDecimal.TEN);
    }

    private static ReportLine line(ReportJob job, String description) {
        return new ReportLine(job.id(), WorkLineKind.PART, description, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN);
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
