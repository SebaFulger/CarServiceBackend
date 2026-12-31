package com.carservice.jobtemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopCurrencyChanging;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

class JobTemplateServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final UUID ID = UUID.randomUUID();
    private static final TemplateLine LABOUR =
            new TemplateLine(WorkLineKind.LABOR, "Manoperă", new BigDecimal("0.500"), null);
    private static final TemplateLine OIL =
            new TemplateLine(WorkLineKind.PART, "Ulei 5W-30", new BigDecimal("4.300"), new BigDecimal("48.90"));

    private static final MaintenanceInterval EVERY_YEAR = new MaintenanceInterval(10_000, 12);

    private final JobTemplateRepository templates = mock();
    private final JobTemplateLineRepository lines = mock();
    private final ShopRepository shops = mock();
    private final AuditLog auditLog = mock();
    private final ApplicationEventPublisher events = mock();
    private final JobTemplateService service =
            new JobTemplateService(templates, lines, shops, auditLog, events, Clock.fixed(NOW, ZoneOffset.UTC));

    private final JobTemplate template = new JobTemplate(details("Schimb ulei", LABOUR, OIL));

    @BeforeEach
    void storeTemplate() {
        ReflectionTestUtils.setField(template, "id", ID);
        ReflectionTestUtils.setField(template, "version", 2);
        when(shops.findAndLockShared(ME.shopId()))
                .thenReturn(Optional.of(new Shop(ME.shopId(), "Atelier Nord", Language.RO)));
        when(templates.findById(ID)).thenReturn(Optional.of(template));
        when(templates.findAndLock(ID)).thenReturn(Optional.of(template));
        when(templates.saveAndFlush(any())).thenAnswer(call -> {
            JobTemplate saved = call.getArgument(0);
            if (saved.getId() == null) {
                ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
                ReflectionTestUtils.setField(saved, "version", 0);
            }
            return saved;
        });
        when(lines.findByJobTemplateIdInOrderByPosition(List.of(ID)))
                .thenReturn(List.of(new JobTemplateLine(ID, 0, LABOUR), new JobTemplateLine(ID, 1, OIL)));
    }

    @Test
    void storesTheLinesInTheirOrderWithTheDecimalsOfTheDatabase() {
        var created = service.create(
                ME,
                new CreateJobTemplateRequest(
                        "Frâne",
                        null,
                        null,
                        List.of(
                                new TemplateLine(
                                        WorkLineKind.PART, "Plăcuțe", new BigDecimal("1"), new BigDecimal("2e2")),
                                new TemplateLine(WorkLineKind.LABOR, "Manoperă", new BigDecimal("1.25"), null)),
                        null));

        assertThat(created.lines())
                .containsExactly(
                        new TemplateLine(
                                WorkLineKind.PART, "Plăcuțe", new BigDecimal("1.000"), new BigDecimal("200.00")),
                        new TemplateLine(WorkLineKind.LABOR, "Manoperă", new BigDecimal("1.250"), null));
        assertThat(savedLines()).extracting(JobTemplateLine::content).isEqualTo(created.lines());
        assertThat(savedLines()).extracting("position").containsExactly(0, 1);
        assertThat(savedLines()).extracting(JobTemplateLine::getJobTemplateId).containsOnly(created.id());
    }

    @Test
    void needsNoLines() {
        assertThat(service.create(ME, new CreateJobTemplateRequest("Diagnoză", null, null, null, null))
                        .lines())
                .isEmpty();
    }

    @Test
    void replacesTheLinesAsAWholeAfterTheTemplateItself() {
        service.update(ME, ID, change(2, OIL));

        var order = inOrder(templates, lines);
        order.verify(templates).saveAndFlush(template);
        order.verify(lines).deleteAllOf(ID);
        order.verify(lines).saveAll(any());
        assertThat(savedLines()).extracting(JobTemplateLine::content).containsExactly(OIL);
        // Nothing else about it has changed, and still its version has to.
        assertThat(template.getUpdatedAt()).isEqualTo(NOW);
        verify(auditLog)
                .recordChange(
                        ME.userId(),
                        AuditAction.UPDATED,
                        AuditSubject.JOB_TEMPLATE,
                        ID,
                        details("Schimb ulei", LABOUR, OIL),
                        details("Schimb ulei", OIL));
    }

    /** An app from before Phase 5 leaves it out. The other tests do, and find it unchanged in the log. */
    @Test
    void changesHowOftenItComesBackOnlyIfThatIsSent() {
        service.update(ME, ID, change(2, OIL));
        assertThat(template.maintenance()).isEqualTo(EVERY_YEAR);

        service.update(
                ME,
                ID,
                new UpdateJobTemplateRequest("Schimb ulei", null, null, null, new MaintenanceInterval(null, null), 2));

        assertThat(template.maintenance()).isEqualTo(MaintenanceInterval.NONE);
    }

    @Test
    void writesNothingIfNothingHasChanged() {
        TemplateLine sameOil =
                new TemplateLine(WorkLineKind.PART, "Ulei 5W-30", new BigDecimal("4.3"), new BigDecimal("48.9"));

        service.update(ME, ID, change(2, LABOUR, sameOil));

        verify(templates, never()).saveAndFlush(any());
        verify(lines, never()).deleteAllOf(any());
        verifyNoInteractions(auditLog);
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        assertRefused(ErrorCode.STALE_VERSION, () -> service.update(ME, ID, change(1, OIL)));
        verify(lines, never()).deleteAllOf(any());
    }

    @Test
    void doesNotFindATemplateThatIsNotInTheShop() {
        UUID other = UUID.randomUUID();

        assertRefused(ErrorCode.JOB_TEMPLATE_NOT_FOUND, () -> service.get(other));
        assertRefused(ErrorCode.JOB_TEMPLATE_NOT_FOUND, () -> service.update(ME, other, change(2, OIL)));
        assertRefused(ErrorCode.JOB_TEMPLATE_NOT_FOUND, () -> service.delete(ME, other));
    }

    @Test
    void logsWhatADeletedTemplateHad() {
        service.delete(ME, ID);

        verify(templates).delete(template);
        verify(events).publishEvent(new JobTemplateDeleted(ID));
        verify(auditLog)
                .recordChange(
                        ME.userId(),
                        AuditAction.DELETED,
                        AuditSubject.JOB_TEMPLATE,
                        ID,
                        details("Schimb ulei", LABOUR, OIL),
                        null);
    }

    @Test
    void givesEachTemplateOfAPageItsOwnLines() {
        JobTemplate withoutLines = new JobTemplate(details("Diagnoză"));
        ReflectionTestUtils.setField(withoutLines, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(withoutLines, "version", 0);
        when(templates.findAll(any())).thenReturn(new PageImpl<>(List.of(withoutLines, template)));
        when(lines.findByJobTemplateIdInOrderByPosition(List.of(withoutLines.getId(), ID)))
                .thenReturn(List.of(new JobTemplateLine(ID, 0, OIL)));

        assertThat(service.list(Pageable.ofSize(20)).items())
                .extracting(JobTemplateResponse::lines)
                .containsExactly(List.of(), List.of(OIL));
    }

    @Test
    void locksTheCurrencyOnceATemplateHasAPrice() {
        var change = new ShopCurrencyChanging(ME.shopId());
        service.keepTheCurrencyOfItsPrices(change);

        when(lines.existsWithPrice()).thenReturn(true);

        assertRefused(ErrorCode.CURRENCY_LOCKED, () -> service.keepTheCurrencyOfItsPrices(change));
    }

    @SuppressWarnings("unchecked")
    private List<JobTemplateLine> savedLines() {
        ArgumentCaptor<Iterable<JobTemplateLine>> saved = ArgumentCaptor.forClass(Iterable.class);
        verify(lines).saveAll(saved.capture());
        return StreamSupport.stream(saved.getValue().spliterator(), false).toList();
    }

    private static JobTemplateDetails details(String name, TemplateLine... lines) {
        return new JobTemplateDetails(name, "Schimb de ulei și filtru", "6 luni", List.of(lines), EVERY_YEAR);
    }

    private static UpdateJobTemplateRequest change(int version, TemplateLine... lines) {
        return new UpdateJobTemplateRequest(
                "Schimb ulei", "Schimb de ulei și filtru", "6 luni", List.of(lines), null, version);
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
