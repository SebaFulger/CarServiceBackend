package com.carservice.servicerecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.appointment.AppointmentsOfJobs;
import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.jobtemplate.JobTemplateSummary;
import com.carservice.jobtemplate.WorkLineKind;
import com.carservice.maintenance.WorkTypes;
import com.carservice.requestkey.WithoutKeys;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopCurrencyChanging;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import com.carservice.vehicle.PastWorkReassigned;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleDeleted;
import com.carservice.vehicle.VehicleRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

class ServiceRecordServiceTest {

    /** Half past midnight on the 22nd in Romania, still the 21st in UTC. */
    private static final Instant NOW = Instant.parse("2026-12-21T22:30:00Z");

    private static final LocalDate TODAY = LocalDate.parse("2026-12-22");

    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID VEHICLE = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID RECORD = UUID.randomUUID();
    private static final UUID COLLEAGUE = UUID.randomUUID();
    private static final UUID FORMER_COLLEAGUE = UUID.randomUUID();

    private static final SignedInUser OWNER = signedIn(Role.OWNER);
    private static final SignedInUser MECHANIC = signedIn(Role.MECHANIC);

    private static final String REASON = "Alt kilometraj la bord";
    private static final LineDetails LABOUR =
            new LineDetails(WorkLineKind.LABOR, "Manoperă", new BigDecimal("1.5"), new BigDecimal("180"));
    private static final LineDetails OIL =
            new LineDetails(WorkLineKind.PART, "Ulei", new BigDecimal("1"), new BigDecimal("120.50"));

    private final ServiceRecordRepository records = mock();
    private final WorkLineRepository lines = mock();
    private final WorkTypes types = mock();
    private final MileageRule mileageRule = mock();
    private final MaintenanceOfJobs maintenance = mock();
    private final AppointmentsOfJobs appointments = mock();
    private final ServiceRecordQueries queries = mock();
    private final VehicleRepository vehicles = mock();
    private final Vehicle vehicle = mock();
    private final UserRepository users = mock();
    private final ShopRepository shops = mock();
    private final AuditLog auditLog = mock();
    private final ApplicationEventPublisher events = mock();
    private final ServiceRecordService service = new ServiceRecordService(
            records,
            lines,
            types,
            mileageRule,
            maintenance,
            appointments,
            queries,
            vehicles,
            users,
            shops,
            WithoutKeys.requestKeys(),
            auditLog,
            events,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeEverything() {
        ServiceRecord record = new ServiceRecord(VEHICLE, CUSTOMER, details(FORMER_COLLEAGUE, LABOUR, OIL));
        ReflectionTestUtils.setField(record, "id", RECORD);
        ReflectionTestUtils.setField(record, "version", 2);
        when(shops.findById(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier Nord", Language.RO)));
        when(shops.findAndLockShared(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier Nord", Language.RO)));
        when(vehicle.getId()).thenReturn(VEHICLE);
        when(vehicle.getCustomerId()).thenReturn(CUSTOMER);
        when(vehicles.findAndLock(VEHICLE)).thenReturn(Optional.of(vehicle));
        for (UUID person : new UUID[] {OWNER.userId(), MECHANIC.userId(), COLLEAGUE}) {
            when(users.find(person)).thenReturn(Optional.of(mock(User.class)));
        }
        when(records.findVehicleId(RECORD)).thenReturn(Optional.of(VEHICLE));
        when(records.findById(RECORD)).thenReturn(Optional.of(record));
        when(records.saveAndFlush(any())).thenAnswer(call -> {
            ServiceRecord saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", RECORD);
            return saved;
        });
        when(lines.findByServiceRecordIdOrderByPosition(RECORD))
                .thenReturn(List.of(new WorkLine(RECORD, 0, LABOUR), new WorkLine(RECORD, 1, OIL)));
        when(queries.find(RECORD)).thenReturn(Optional.of(mock(ServiceRecordItem.class)));
    }

    @Test
    void acceptsWorkDoneTodayInTheShop() {
        assertThat(service.create(MECHANIC, null, work(MECHANIC.userId(), TODAY)))
                .isNotNull();
        assertInvalid(
                "serviceDate",
                FieldErrorCode.IN_FUTURE,
                () -> service.create(MECHANIC, null, work(MECHANIC.userId(), TODAY.plusDays(1))));
        assertInvalid(
                "serviceDate",
                FieldErrorCode.IN_FUTURE,
                () -> service.update(OWNER, RECORD, null, correction(FORMER_COLLEAGUE, TODAY.plusDays(1), 2)));
    }

    @Test
    void refusesADayBeforeNineteenFifty() {
        LocalDate first = LocalDate.parse("1950-01-01");
        LocalDate dayBefore = LocalDate.parse("1949-12-31");

        assertThat(service.create(OWNER, null, work(COLLEAGUE, first))).isNotNull();
        assertInvalid(
                "serviceDate",
                FieldErrorCode.OUT_OF_RANGE,
                () -> service.create(OWNER, null, work(COLLEAGUE, dayBefore)));
        assertInvalid(
                "serviceDate",
                FieldErrorCode.OUT_OF_RANGE,
                () -> service.update(OWNER, RECORD, null, correction(FORMER_COLLEAGUE, dayBefore, 2)));
    }

    @Test
    void letsAnOwnerNameAnyoneInTheShop() {
        assertThat(service.create(OWNER, null, work(COLLEAGUE, TODAY))).isNotNull();
        assertRefused(ErrorCode.USER_NOT_FOUND, () -> service.create(OWNER, null, work(FORMER_COLLEAGUE, TODAY)));
    }

    @Test
    void letsAMechanicNameOnlyThemselves() {
        assertRefused(ErrorCode.FORBIDDEN, () -> service.create(MECHANIC, null, work(COLLEAGUE, TODAY)));
        assertRefused(ErrorCode.FORBIDDEN, () -> service.create(MECHANIC, null, work(UUID.randomUUID(), TODAY)));
        verify(records, never()).saveAndFlush(any());
    }

    @Test
    void refusesWorkOnAVehicleThatIsNotInTheShop() {
        when(shops.findAndLockShared(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier Nord", Language.RO)));
        when(vehicles.findAndLock(VEHICLE)).thenReturn(Optional.empty());

        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, () -> service.create(OWNER, null, work(COLLEAGUE, TODAY)));
    }

    @Test
    void remembersWhoOwnsTheVehicleNow() {
        service.create(OWNER, null, work(COLLEAGUE, TODAY));

        var saved = ArgumentCaptor.forClass(ServiceRecord.class);
        verify(records).saveAndFlush(saved.capture());
        assertThat(ReflectionTestUtils.getField(saved.getValue(), "customerId")).isEqualTo(CUSTOMER);
    }

    /** In the order in which everybody locks: the shop, the mechanic of the appointment, the vehicle, the appointment. */
    @Test
    void locksTheMechanicOfTheAppointmentBeforeTheVehicle() {
        UUID visit = UUID.randomUUID();

        service.create(OWNER, null, workFrom(visit, ServiceRecordStatus.IN_PROGRESS));

        var order = inOrder(shops, appointments, vehicles, records);
        order.verify(shops).findAndLockShared(SHOP);
        order.verify(appointments).prepareToStart(visit);
        order.verify(vehicles).findAndLock(VEHICLE);
        order.verify(records).saveAndFlush(any());
        order.verify(appointments).start(OWNER, visit, RECORD, vehicle, false);
    }

    @Test
    void locksTheMechanicBeforeTheVehicleToDeleteAJobToo() {
        ServiceRecord stored = records.findById(RECORD).orElseThrow();
        when(records.findAndLock(RECORD)).thenReturn(Optional.of(stored));

        service.delete(OWNER, RECORD);

        var order = inOrder(appointments, vehicles, records);
        order.verify(appointments).prepareToForget(RECORD);
        order.verify(vehicles).findAndLock(VEHICLE);
        order.verify(records).delete(stored);
        order.verify(appointments).forget(RECORD);
    }

    @Test
    void finishesTheAppointmentOnlyWithTheJobItself() {
        UUID visit = UUID.randomUUID();
        service.create(OWNER, null, workFrom(visit, ServiceRecordStatus.INVOICED));
        verify(appointments).start(OWNER, visit, RECORD, vehicle, true);

        // The stored job is done already.
        service.update(OWNER, RECORD, null, correction(FORMER_COLLEAGUE, TODAY.minusDays(1), 2));
        verify(appointments, never()).finish(any(), any());

        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DRAFT));
        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.INVOICED));
        verify(appointments).finish(OWNER, RECORD);
    }

    @Test
    void savesNothingWithAMileageThatDoesNotFit() {
        when(mileageRule.apply(any(), any(), any(), any())).thenThrow(ApiException.mileageConflict());

        assertRefused(ErrorCode.MILEAGE_CONFLICT, () -> service.create(OWNER, null, work(COLLEAGUE, TODAY)));
        assertRefused(
                ErrorCode.MILEAGE_CONFLICT,
                () -> service.update(OWNER, RECORD, null, correction(COLLEAGUE, TODAY.minusDays(1), 2)));

        verify(records, never()).saveAndFlush(any());
        verifyNoInteractions(auditLog);
    }

    /** What an owner has once insisted on can be edited by a mechanic, as long as mileage and day stay. */
    @Test
    void asksAboutTheMileageOnlyWhenItOrTheDayChanges() {
        service.update(OWNER, RECORD, null, correction(COLLEAGUE, TODAY, 2));
        verifyNoInteractions(mileageRule);

        service.update(OWNER, RECORD, null, correction(COLLEAGUE, TODAY.minusDays(1), 2));
        verify(mileageRule).apply(eq(vehicle), eq(RECORD), any(), isNull());
    }

    @Test
    void logsTheReasonOfAnOverrideInsteadOfTheOrdinaryEntry() {
        when(mileageRule.apply(any(), any(), any(), eq(REASON))).thenReturn(REASON);

        service.create(OWNER, null, workWithReason(OWNER.userId()));

        verify(auditLog)
                .recordMileageOverride(
                        OWNER.userId(),
                        AuditSubject.SERVICE_RECORD,
                        RECORD,
                        null,
                        new WorkDetails(
                                OWNER.userId(),
                                TODAY,
                                5,
                                "Ceas de bord",
                                ServiceRecordStatus.DONE,
                                null,
                                List.of(),
                                Set.of()),
                        REASON);
        verify(auditLog, never()).recordChange(any(), any(), any(), any(), any(), any());
    }

    @Test
    void logsNoReasonThatWasNotNeeded() {
        service.create(OWNER, null, workWithReason(OWNER.userId()));

        verify(auditLog)
                .recordChange(
                        eq(OWNER.userId()),
                        eq(AuditAction.CREATED),
                        eq(AuditSubject.SERVICE_RECORD),
                        eq(RECORD),
                        isNull(),
                        any());
    }

    @Test
    void takesAReasonOnlyFromAnOwner() {
        assertRefused(ErrorCode.FORBIDDEN, () -> service.create(MECHANIC, null, workWithReason(MECHANIC.userId())));
        assertRefused(
                ErrorCode.FORBIDDEN,
                () -> service.update(
                        MECHANIC,
                        RECORD,
                        null,
                        new UpdateServiceRecordRequest(
                                FORMER_COLLEAGUE,
                                TODAY,
                                5,
                                "x",
                                ServiceRecordStatus.DONE,
                                null,
                                null,
                                null,
                                REASON,
                                2)));
        verifyNoInteractions(mileageRule);
    }

    @Test
    void locksTheVehicleBeforeItReadsTheRecord() {
        service.update(OWNER, RECORD, null, correction(COLLEAGUE, TODAY, 2));

        var order = inOrder(vehicles, records);
        order.verify(vehicles).findAndLock(VEHICLE);
        order.verify(records).findById(RECORD);
    }

    @Test
    void letsAMechanicCorrectAnyRecordButNotWhoDidTheWork() {
        assertThat(service.update(MECHANIC, RECORD, null, correction(FORMER_COLLEAGUE, TODAY, 2)))
                .isNotNull();
        assertRefused(
                ErrorCode.FORBIDDEN,
                () -> service.update(MECHANIC, RECORD, null, correction(MECHANIC.userId(), TODAY, 2)));
    }

    @Test
    void refusesToPutAFormerColleagueOnARecord() {
        service.update(OWNER, RECORD, null, correction(COLLEAGUE, TODAY, 2));

        assertRefused(
                ErrorCode.USER_NOT_FOUND,
                () -> service.update(OWNER, RECORD, null, correction(FORMER_COLLEAGUE, TODAY, 2)));
    }

    @Test
    void reportsAnOldVersionBeforeWhoDidTheWork() {
        assertRefused(
                ErrorCode.STALE_VERSION, () -> service.update(MECHANIC, RECORD, null, correction(COLLEAGUE, TODAY, 1)));
    }

    @Test
    void doesNotFindARecordThatIsNotInTheShop() {
        UUID other = UUID.randomUUID();

        assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> service.get(other));
        assertRefused(
                ErrorCode.SERVICE_RECORD_NOT_FOUND,
                () -> service.update(OWNER, other, null, correction(COLLEAGUE, TODAY, 2)));
        assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> service.delete(OWNER, other));
    }

    @Test
    void refusesAPeriodThatEndsBeforeItStarts() {
        when(queries.findAll(any(), any())).thenReturn(Page.empty());

        service.list(between(TODAY, TODAY), Pageable.ofSize(20));
        assertInvalid(
                "to",
                FieldErrorCode.OUT_OF_RANGE,
                () -> service.list(between(TODAY, TODAY.minusDays(1)), Pageable.ofSize(20)));
    }

    @Test
    void deletesTheRecordsOfADeletedVehicle() {
        service.deleteAllOf(new VehicleDeleted(OWNER.shopId(), VEHICLE));

        verify(records).deleteAllOfVehicle(VEHICLE);
    }

    @Test
    void tellsWhoeverHasSomethingOfADeletedRecord() {
        Optional<ServiceRecord> stored = records.findById(RECORD);
        when(records.findAndLock(RECORD)).thenReturn(stored);

        service.delete(OWNER, RECORD);

        verify(events).publishEvent(new ServiceRecordDeleted(OWNER.shopId(), RECORD));
        // In the order of an erasure, or the two could wait for each other.
        var order = inOrder(vehicles, records);
        order.verify(vehicles).findAndLock(VEHICLE);
        order.verify(records).findAndLock(RECORD);
    }

    @Test
    void putsPastWorkOnTheRightCustomer() {
        UUID right = UUID.randomUUID();

        service.nameTheRightCustomer(new PastWorkReassigned(MECHANIC, VEHICLE, CUSTOMER, right));

        verify(records).replaceCustomer(VEHICLE, CUSTOMER, right);
    }

    @Test
    void letsOnlyAnOwnerChangeTheCustomerOfAnInvoice() {
        UUID right = UUID.randomUUID();
        when(records.existsInvoiced(VEHICLE, CUSTOMER)).thenReturn(true);

        assertRefused(
                ErrorCode.FORBIDDEN,
                () -> service.nameTheRightCustomer(new PastWorkReassigned(MECHANIC, VEHICLE, CUSTOMER, right)));
        verify(records, never()).replaceCustomer(any(), any(), any());

        service.nameTheRightCustomer(new PastWorkReassigned(OWNER, VEHICLE, CUSTOMER, right));
        verify(records).replaceCustomer(VEHICLE, CUSTOMER, right);
    }

    @Test
    void locksTheCurrencyOnceThereIsWork() {
        var change = new ShopCurrencyChanging(SHOP);
        service.keepTheCurrencyOfItsAmounts(change);

        when(records.existsBy()).thenReturn(true);
        assertRefused(ErrorCode.CURRENCY_LOCKED, () -> service.keepTheCurrencyOfItsAmounts(change));
    }

    @Test
    void storesAmountsWithTheDecimalsOfTheDatabaseAndNeverRoundsThem() {
        assertThat(line("2", "1e3").unitPrice()).isEqualTo(new BigDecimal("1000.00"));
        assertThat(line("4.5", "1").quantity()).isEqualTo(new BigDecimal("4.500"));
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(() -> line("1", "0.001"));
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(() -> line("0.0001", "1"));
    }

    @Test
    void roundsEachLineHalfUpAndAddsUpWhatIsRounded() {
        assertThat(line("0.333", "0.10").total()).isEqualTo(new BigDecimal("0.03"));
        assertThat(line("1.5", "10.01").total()).isEqualTo(new BigDecimal("15.02"));
        assertThat(details(COLLEAGUE, line("0.5", "0.01"), line("0.5", "0.01")).total())
                .isEqualTo(new BigDecimal("0.02"));
        assertThat(details(COLLEAGUE).total()).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void refusesATotalThatDoesNotFit() {
        var almost = new WorkLineRequest(WorkLineKind.PART, "x", new BigDecimal("1"), new BigDecimal("9999999999.99"));
        var oneBan = new WorkLineRequest(WorkLineKind.PART, "x", new BigDecimal("1"), new BigDecimal("0.01"));

        assertThat(service.create(OWNER, null, work(COLLEAGUE, ServiceRecordStatus.DONE, almost)))
                .isNotNull();
        assertInvalid(
                "lines",
                FieldErrorCode.OUT_OF_RANGE,
                () -> service.create(OWNER, null, work(COLLEAGUE, ServiceRecordStatus.DONE, almost, oneBan)));
        assertInvalid(
                "lines",
                FieldErrorCode.OUT_OF_RANGE,
                () -> service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DONE, almost, oneBan)));
    }

    @Test
    void letsOnlyAnOwnerSetOrTouchAnInvoice() {
        assertRefused(
                ErrorCode.FORBIDDEN,
                () -> service.create(MECHANIC, null, work(MECHANIC.userId(), ServiceRecordStatus.INVOICED)));
        assertRefused(
                ErrorCode.FORBIDDEN,
                () -> service.update(MECHANIC, RECORD, null, change(ServiceRecordStatus.INVOICED)));
        verify(records, never()).saveAndFlush(any());

        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.INVOICED));

        assertRefused(
                ErrorCode.FORBIDDEN, () -> service.update(MECHANIC, RECORD, null, change(ServiceRecordStatus.DONE)));
        assertRefused(
                ErrorCode.FORBIDDEN,
                () -> service.update(MECHANIC, RECORD, null, change(ServiceRecordStatus.INVOICED)));
        assertThat(service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DONE)))
                .isNotNull();
    }

    @Test
    void replacesTheLinesAfterTheRecordItself() {
        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DONE, request(OIL)));

        var order = inOrder(records, lines);
        order.verify(records).saveAndFlush(any());
        order.verify(lines).deleteAllOf(RECORD);
        order.verify(lines).saveAll(any());
        // Otherwise a change of lines alone would leave the version as it is.
        assertThat(records.findById(RECORD).orElseThrow().getUpdatedAt()).isEqualTo(NOW);
        verify(auditLog)
                .recordChange(
                        OWNER.userId(),
                        AuditAction.UPDATED,
                        AuditSubject.SERVICE_RECORD,
                        RECORD,
                        details(FORMER_COLLEAGUE, LABOUR, OIL),
                        details(FORMER_COLLEAGUE, OIL));
    }

    @Test
    void writesNothingIfNothingHasChangedAndLeavesTheLinesIfTheyHaveNot() {
        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DONE, request(LABOUR), request(OIL)));
        verify(records, never()).saveAndFlush(any());

        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DRAFT, request(LABOUR), request(OIL)));
        verify(records).saveAndFlush(any());
        verify(lines, never()).deleteAllOf(any());
    }

    /** An app from before Phase 5 sends no types. An empty list clears them, and makes a new version like any change. */
    @Test
    void changesTheTypesOnlyIfTheyAreSent() {
        UUID oil = UUID.randomUUID();
        UUID brakes = UUID.randomUUID();
        when(types.of(List.of(RECORD))).thenReturn(Map.of(RECORD, List.of(new JobTemplateSummary(oil, "Ulei"))));
        when(maintenance.findAndLockTypes(List.of(brakes))).thenReturn(Set.of(brakes));

        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DONE, request(LABOUR), request(OIL)));
        verify(maintenance, never()).save(any(), any(), any());

        service.update(OWNER, RECORD, null, withTypes(List.of(brakes)));
        service.update(OWNER, RECORD, null, withTypes(List.of()));

        var saved = ArgumentCaptor.forClass(WorkDetails.class);
        verify(maintenance, times(2)).save(eq(VEHICLE), eq(RECORD), saved.capture());
        assertThat(saved.getAllValues())
                .extracting(WorkDetails::jobTemplateIds)
                .containsExactly(Set.of(brakes), Set.of());
        assertThat(records.findById(RECORD).orElseThrow().getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void announcesOpenWorkThatSomebodyElseHasGivenAway() {
        service.create(OWNER, null, work(COLLEAGUE, ServiceRecordStatus.DRAFT));
        verify(events).publishEvent(new WorkAssigned(SHOP, RECORD, COLLEAGUE));

        service.update(OWNER, RECORD, null, given(COLLEAGUE, ServiceRecordStatus.IN_PROGRESS, 2));
        verify(events, times(2)).publishEvent(new WorkAssigned(SHOP, RECORD, COLLEAGUE));
    }

    /** One's own work, work that is finished, and work that they had already. */
    @Test
    void announcesNothingThatIsNoNews() {
        service.create(MECHANIC, null, work(MECHANIC.userId(), ServiceRecordStatus.DRAFT));
        service.create(OWNER, null, work(OWNER.userId(), ServiceRecordStatus.IN_PROGRESS));
        service.create(OWNER, null, work(COLLEAGUE, ServiceRecordStatus.DONE));
        service.create(OWNER, null, work(COLLEAGUE, ServiceRecordStatus.INVOICED));
        service.update(OWNER, RECORD, null, change(ServiceRecordStatus.DRAFT));
        service.update(OWNER, RECORD, null, given(COLLEAGUE, ServiceRecordStatus.DONE, 2));

        verifyNoInteractions(events);
    }

    private static UpdateServiceRecordRequest given(UUID mechanic, ServiceRecordStatus status, int version) {
        return new UpdateServiceRecordRequest(
                mechanic, TODAY, 125_000, "Schimb ulei", status, null, null, null, null, version);
    }

    private static CreateServiceRecordRequest workWithReason(UUID mechanic) {
        return new CreateServiceRecordRequest(
                VEHICLE, mechanic, TODAY, 5, "Ceas de bord", ServiceRecordStatus.DONE, null, null, null, null, REASON);
    }

    private static CreateServiceRecordRequest workFrom(UUID appointment, ServiceRecordStatus status) {
        return new CreateServiceRecordRequest(
                VEHICLE, OWNER.userId(), TODAY, 125_000, "Schimb ulei", status, null, null, null, appointment, null);
    }

    private static LineDetails line(String quantity, String unitPrice) {
        return new LineDetails(WorkLineKind.PART, "x", new BigDecimal(quantity), new BigDecimal(unitPrice));
    }

    private static WorkLineRequest request(LineDetails line) {
        return new WorkLineRequest(line.kind(), line.description(), line.quantity(), line.unitPrice());
    }

    private static SignedInUser signedIn(Role role) {
        return new SignedInUser(UUID.randomUUID(), SHOP, UUID.randomUUID(), role);
    }

    private static WorkDetails details(UUID mechanic, LineDetails... lines) {
        return new WorkDetails(
                mechanic, TODAY, 125_000, "Schimb ulei", ServiceRecordStatus.DONE, null, List.of(lines), Set.of());
    }

    private static CreateServiceRecordRequest work(UUID mechanic, LocalDate serviceDate) {
        return new CreateServiceRecordRequest(
                VEHICLE,
                mechanic,
                serviceDate,
                125_000,
                "Schimb ulei",
                ServiceRecordStatus.DONE,
                null,
                null,
                null,
                null,
                null);
    }

    private static CreateServiceRecordRequest work(
            UUID mechanic, ServiceRecordStatus status, WorkLineRequest... lines) {
        return new CreateServiceRecordRequest(
                VEHICLE, mechanic, TODAY, 125_000, "Schimb ulei", status, null, List.of(lines), null, null, null);
    }

    private static UpdateServiceRecordRequest correction(UUID mechanic, LocalDate serviceDate, int version) {
        return new UpdateServiceRecordRequest(
                mechanic,
                serviceDate,
                125_000,
                "Schimb ulei",
                ServiceRecordStatus.DONE,
                null,
                null,
                null,
                null,
                version);
    }

    /** Of the stored record, which has a line of labour and one of oil. */
    private static UpdateServiceRecordRequest change(ServiceRecordStatus status, WorkLineRequest... lines) {
        return new UpdateServiceRecordRequest(
                FORMER_COLLEAGUE, TODAY, 125_000, "Schimb ulei", status, null, List.of(lines), null, null, 2);
    }

    /** Otherwise the stored record as it is. */
    private static UpdateServiceRecordRequest withTypes(List<UUID> types) {
        List<WorkLineRequest> lines = List.of(request(LABOUR), request(OIL));
        return new UpdateServiceRecordRequest(
                FORMER_COLLEAGUE, TODAY, 125_000, "Schimb ulei", ServiceRecordStatus.DONE, null, lines, types, null, 2);
    }

    private static ServiceRecordFilter between(LocalDate from, LocalDate to) {
        return new ServiceRecordFilter(null, null, null, null, null, from, to);
    }

    private static void assertInvalid(String field, FieldErrorCode problem, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .satisfies(refusal ->
                        assertThat(refusal.fieldErrors()).containsExactly(new ApiFieldError(field, problem)));
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
