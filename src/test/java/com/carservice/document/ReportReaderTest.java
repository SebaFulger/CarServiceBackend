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
import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.servicerecord.WorkLines;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.ShopToken;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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
    private static final ShopToken TOKEN = ShopToken.generate(SHOP);

    /** Half past midnight in Romania, and still the day before in UTC. */
    private static final Instant NOW = Instant.parse("2026-12-29T22:30:00Z");

    private static final Instant EXPIRY = NOW.plusSeconds(60);
    private static final Report.Owner OF_TODAY = new Report.Owner("Dan Rus", null);
    private static final Report.Owner OF_THEN = new Report.Owner("Ana Pop", null);

    private final ReportRepository reports = mock();
    private final WorkLines lines = mock();
    private final ShareLinkRepository links = mock();
    private final ShopRepository shops = mock();
    private final ReportReader reader =
            new ReportReader(reports, lines, links, shops, Clock.fixed(NOW, ZoneOffset.UTC));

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
        when(lines.of(List.of(oil.id(), brakes.id(), look.id())))
                .thenReturn(Map.of(
                        brakes.id(), List.of(line("Plăcuțe"), line("Discuri")), oil.id(), List.of(line("Ulei"))));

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

    /** Whoever has the link learns what was done to the car, and nothing about anybody. */
    @Test
    void takesEverybodyOutOfASharedReport() {
        share(null);
        when(reports.findFinishedJobs(eq(CAR), any())).thenReturn(List.of(job(ServiceRecordStatus.DONE)));

        ReportForStrangers shared = reader.shared(TOKEN);

        assertThat(shared.expiresAt()).isEqualTo(EXPIRY);
        assertThat(shared.report().owner()).isNull();
        assertThat(shared.report().shop().taxId()).isNull();
        assertThat(shared.report().car().mileageKm()).isNull();
        assertThat(shared.report().jobs()).singleElement().matches(job -> job.mechanic() == null);
    }

    @Test
    void sharesASingleJobOnlyOnceItIsFinished() {
        ReportJob done = job(ServiceRecordStatus.DONE);
        ReportJob open = job(ServiceRecordStatus.IN_PROGRESS);
        when(reports.findJob(done.id())).thenReturn(Optional.of(done));
        when(reports.findJob(open.id())).thenReturn(Optional.of(open));

        share(done.id());
        assertThat(reader.shared(TOKEN).report().title()).isEqualTo(DocumentText.JOB_REPORT);
        assertThat(reader.shared(TOKEN).report().jobs()).hasSize(1);
        share(open.id());
        assertThat(reader.shared(TOKEN).report().jobs()).isEmpty();
    }

    private void share(UUID serviceRecordId) {
        var details = new ShareLinkDetails(CAR, serviceRecordId, EXPIRY);
        when(links.findWorking(TOKEN.hash(), NOW))
                .thenReturn(Optional.of(new ShareLink(details, TOKEN.hash(), UUID.randomUUID(), NOW)));
    }

    @Test
    void refusesWhatIsNotThere() {
        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, () -> reader.history(SHOP, UUID.randomUUID()));
        assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> reader.job(SHOP, UUID.randomUUID()));
        assertRefused(ErrorCode.LINK_NOT_VALID, () -> reader.shared(ShopToken.generate(SHOP)));
    }

    private static ReportJob job(ServiceRecordStatus status) {
        return new ReportJob(
                UUID.randomUUID(), CAR, LocalDate.of(2026, 1, 15), 1000, "Vlad", "Work", status, null, BigDecimal.TEN);
    }

    private static WorkLineResponse line(String description) {
        return new WorkLineResponse(WorkLineKind.PART, description, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN);
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
