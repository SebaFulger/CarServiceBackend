package com.carservice.servicerecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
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
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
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

    private final ServiceRecordRepository records = mock();
    private final ServiceRecordQueries queries = mock();
    private final VehicleRepository vehicles = mock();
    private final Vehicle vehicle = mock();
    private final UserRepository users = mock();
    private final ShopRepository shops = mock();
    private final ServiceRecordService service = new ServiceRecordService(
            records, queries, vehicles, users, shops, mock(), Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeEverything() {
        ServiceRecord record = new ServiceRecord(VEHICLE, CUSTOMER, details(FORMER_COLLEAGUE));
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
        when(queries.find(RECORD)).thenReturn(Optional.of(mock(ServiceRecordResponse.class)));
    }

    @Test
    void acceptsWorkDoneTodayInTheShop() {
        assertThat(service.create(MECHANIC, work(MECHANIC.userId(), TODAY))).isNotNull();
        assertInvalid(
                "serviceDate",
                FieldErrorCode.IN_FUTURE,
                () -> service.create(MECHANIC, work(MECHANIC.userId(), TODAY.plusDays(1))));
        assertInvalid(
                "serviceDate",
                FieldErrorCode.IN_FUTURE,
                () -> service.update(OWNER, RECORD, correction(FORMER_COLLEAGUE, TODAY.plusDays(1), 2)));
    }

    @Test
    void refusesADayBeforeNineteenFifty() {
        LocalDate first = LocalDate.parse("1950-01-01");
        LocalDate dayBefore = LocalDate.parse("1949-12-31");

        assertThat(service.create(OWNER, work(COLLEAGUE, first))).isNotNull();
        assertInvalid(
                "serviceDate", FieldErrorCode.OUT_OF_RANGE, () -> service.create(OWNER, work(COLLEAGUE, dayBefore)));
        assertInvalid(
                "serviceDate",
                FieldErrorCode.OUT_OF_RANGE,
                () -> service.update(OWNER, RECORD, correction(FORMER_COLLEAGUE, dayBefore, 2)));
    }

    @Test
    void letsAnOwnerNameAnyoneInTheShop() {
        assertThat(service.create(OWNER, work(COLLEAGUE, TODAY))).isNotNull();
        assertRefused(ErrorCode.USER_NOT_FOUND, () -> service.create(OWNER, work(FORMER_COLLEAGUE, TODAY)));
    }

    @Test
    void letsAMechanicNameOnlyThemselves() {
        assertRefused(ErrorCode.FORBIDDEN, () -> service.create(MECHANIC, work(COLLEAGUE, TODAY)));
        assertRefused(ErrorCode.FORBIDDEN, () -> service.create(MECHANIC, work(UUID.randomUUID(), TODAY)));
        verify(records, never()).saveAndFlush(any());
    }

    @Test
    void refusesWorkOnAVehicleThatIsNotInTheShop() {
        when(shops.findAndLockShared(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier Nord", Language.RO)));
        when(vehicles.findAndLock(VEHICLE)).thenReturn(Optional.empty());

        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, () -> service.create(OWNER, work(COLLEAGUE, TODAY)));
    }

    @Test
    void remembersWhoOwnsTheVehicleNow() {
        service.create(OWNER, work(COLLEAGUE, TODAY));

        var saved = ArgumentCaptor.forClass(ServiceRecord.class);
        verify(records).saveAndFlush(saved.capture());
        assertThat(ReflectionTestUtils.getField(saved.getValue(), "customerId")).isEqualTo(CUSTOMER);
    }

    @Test
    void passesTheMileageOfTheNewestWorkOnToTheVehicle() {
        newestIs(RECORD);

        service.create(OWNER, work(COLLEAGUE, TODAY));

        verify(vehicle).updateMileage(125_000);
    }

    @Test
    void leavesTheMileageOfTheVehicleAloneForOlderWork() {
        newestIs(UUID.randomUUID());

        service.create(OWNER, work(COLLEAGUE, TODAY));
        service.update(OWNER, RECORD, correction(COLLEAGUE, TODAY.minusDays(1), 2));

        verify(vehicle, never()).updateMileage(anyInt());
    }

    /** Someone may have read a higher one off the vehicle in the meantime. */
    @Test
    void passesNoMileageOnWhenOnlySomethingElseIsCorrected() {
        newestIs(RECORD);

        service.update(OWNER, RECORD, correction(COLLEAGUE, TODAY, 2));
        verify(vehicle, never()).updateMileage(anyInt());

        service.update(OWNER, RECORD, correction(COLLEAGUE, TODAY.minusDays(1), 2));
        verify(vehicle).updateMileage(125_000);
    }

    @Test
    void locksTheVehicleBeforeItReadsTheRecord() {
        service.update(OWNER, RECORD, correction(COLLEAGUE, TODAY, 2));

        var order = inOrder(vehicles, records);
        order.verify(vehicles).findAndLock(VEHICLE);
        order.verify(records).findById(RECORD);
    }

    @Test
    void letsAMechanicCorrectAnyRecordButNotWhoDidTheWork() {
        assertThat(service.update(MECHANIC, RECORD, correction(FORMER_COLLEAGUE, TODAY, 2)))
                .isNotNull();
        assertRefused(
                ErrorCode.FORBIDDEN, () -> service.update(MECHANIC, RECORD, correction(MECHANIC.userId(), TODAY, 2)));
    }

    @Test
    void refusesToPutAFormerColleagueOnARecord() {
        service.update(OWNER, RECORD, correction(COLLEAGUE, TODAY, 2));

        assertRefused(
                ErrorCode.USER_NOT_FOUND, () -> service.update(OWNER, RECORD, correction(FORMER_COLLEAGUE, TODAY, 2)));
    }

    @Test
    void reportsAnOldVersionBeforeWhoDidTheWork() {
        assertRefused(ErrorCode.STALE_VERSION, () -> service.update(MECHANIC, RECORD, correction(COLLEAGUE, TODAY, 1)));
    }

    @Test
    void doesNotFindARecordThatIsNotInTheShop() {
        UUID other = UUID.randomUUID();

        assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> service.get(other));
        assertRefused(
                ErrorCode.SERVICE_RECORD_NOT_FOUND,
                () -> service.update(OWNER, other, correction(COLLEAGUE, TODAY, 2)));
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
        service.deleteAllOf(new VehicleDeleted(VEHICLE));

        verify(records).deleteAllOfVehicle(VEHICLE);
    }

    @Test
    void putsPastWorkOnTheRightCustomer() {
        UUID right = UUID.randomUUID();

        service.nameTheRightCustomer(new PastWorkReassigned(VEHICLE, CUSTOMER, right));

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
    void storesAmountsWithTwoDecimalsAndNeverRounds() {
        assertThat(amount("1e3")).isEqualTo(new BigDecimal("1000.00"));
        assertThat(amount("12.5")).isEqualTo(new BigDecimal("12.50"));
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(() -> amount("0.001"));
    }

    private void newestIs(UUID id) {
        ServiceRecord newest = mock();
        when(newest.getId()).thenReturn(id);
        when(records.findFirstByVehicleIdOrderByServiceDateDescIdDesc(VEHICLE)).thenReturn(Optional.of(newest));
    }

    private static BigDecimal amount(String sent) {
        return new WorkDetails(COLLEAGUE, TODAY, 1, "x", new BigDecimal(sent)).total();
    }

    private static SignedInUser signedIn(Role role) {
        return new SignedInUser(UUID.randomUUID(), SHOP, UUID.randomUUID(), role);
    }

    private static WorkDetails details(UUID mechanic) {
        return new WorkDetails(mechanic, TODAY, 125_000, "Schimb ulei", new BigDecimal("390.50"));
    }

    private static CreateServiceRecordRequest work(UUID mechanic, LocalDate serviceDate) {
        return new CreateServiceRecordRequest(
                VEHICLE, mechanic, serviceDate, 125_000, "Schimb ulei", new BigDecimal("390.50"));
    }

    private static UpdateServiceRecordRequest correction(UUID mechanic, LocalDate serviceDate, int version) {
        return new UpdateServiceRecordRequest(
                mechanic, serviceDate, 125_000, "Schimb ulei", new BigDecimal("390.50"), version);
    }

    private static ServiceRecordFilter between(LocalDate from, LocalDate to) {
        return new ServiceRecordFilter(null, null, null, from, to);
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
