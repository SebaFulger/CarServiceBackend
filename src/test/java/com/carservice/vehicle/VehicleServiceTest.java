package com.carservice.vehicle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.requestkey.WithoutKeys;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

class VehicleServiceTest {

    private static final UUID ID = UUID.randomUUID();
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);

    /** The last evening of 2026 in Romania, and the first minutes of 2027 there while UTC is still in 2026. */
    private static final Instant BEFORE_MIDNIGHT = Instant.parse("2026-12-31T21:59:00Z");

    private static final Instant AFTER_MIDNIGHT = Instant.parse("2026-12-31T22:01:00Z");

    private static final SignedInUser OWNER =
            new SignedInUser(UUID.randomUUID(), ME.shopId(), UUID.randomUUID(), Role.OWNER);

    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID FORMER_CUSTOMER = UUID.randomUUID();

    private final VehicleRepository vehicles = mock();
    private final VehicleQueries queries = mock();
    private final CustomerRepository customers = mock();
    private final AuditLog auditLog = mock();
    private final ShopRepository shops = mock();
    private final ApplicationEventPublisher events = mock();

    @BeforeEach
    void storeVehicle() {
        Vehicle vehicle = new Vehicle(ofYear(2014).details());
        ReflectionTestUtils.setField(vehicle, "id", ID);
        ReflectionTestUtils.setField(vehicle, "version", 2);
        when(shops.findById(ME.shopId())).thenReturn(Optional.of(new Shop(ME.shopId(), "Atelier Nord", Language.RO)));
        when(vehicles.findById(ID)).thenReturn(Optional.of(vehicle));
        when(vehicles.findAndLock(ID)).thenReturn(Optional.of(vehicle));
        when(vehicles.saveAndFlush(any())).thenAnswer(call -> {
            Vehicle saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "version", 0);
            when(queries.find(saved.getId())).thenReturn(Optional.of(VehicleResponse.from(saved, null)));
            return saved;
        });
        when(customers.findAndLockShared(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));
    }

    @Test
    void acceptsAYearUpToTheNextOne() {
        assertThat(serviceAt(BEFORE_MIDNIGHT).create(ME, null, ofYear(2027)).year())
                .isEqualTo(2027);
        assertThat(serviceAt(BEFORE_MIDNIGHT).create(ME, null, ofYear(null)).year())
                .isNull();
    }

    @Test
    void judgesTheYearByTheCalendarOfTheShop() {
        assertYearRefused(() -> serviceAt(BEFORE_MIDNIGHT).create(ME, null, ofYear(2028)));

        assertThat(serviceAt(AFTER_MIDNIGHT).create(ME, null, ofYear(2028)).year())
                .isEqualTo(2028);
    }

    @Test
    void checksTheYearOfAnUpdateToo() {
        assertYearRefused(() -> serviceAt(BEFORE_MIDNIGHT).update(ME, ID, change(2028, 2)));
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        assertRefused(ErrorCode.STALE_VERSION, () -> serviceAt(BEFORE_MIDNIGHT).update(ME, ID, change(2015, 1)));

        verify(vehicles, never()).saveAndFlush(any());
    }

    @Test
    void doesNotPutAVehicleOnACustomerWhoIsNotInTheShop() {
        UUID other = UUID.randomUUID();

        assertRefused(
                ErrorCode.CUSTOMER_NOT_FOUND, () -> serviceAt(BEFORE_MIDNIGHT).create(ME, null, ownedBy(other)));
        verify(vehicles, never()).saveAndFlush(any());

        serviceAt(BEFORE_MIDNIGHT).create(ME, null, ownedBy(CUSTOMER));
        verify(vehicles).saveAndFlush(argThat(saved -> CUSTOMER.equals(saved.getCustomerId())));
    }

    @Test
    void leavesPastWorkWithTheOwnerWhoSoldTheVehicle() {
        serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ownedVehicle(), givenTo(CUSTOMER, CustomerChangeMode.TRANSFER));

        verify(events).publishEvent(new VehicleLocking(ME.shopId(), ID));
        verify(events).publishEvent(new VehicleTransferred(ID));
        verifyNoMoreInteractions(events);
        verifyLogged(AuditAction.CUSTOMER_CHANGED);
    }

    @Test
    void correctsThePastWorkOfAVehicleThatWasOnTheWrongCustomer() {
        serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ownedVehicle(), givenTo(CUSTOMER, CustomerChangeMode.CORRECTION));

        verify(events).publishEvent(new VehicleLocking(ME.shopId(), ID));
        verify(events).publishEvent(new PastWorkReassigned(ME, ID, FORMER_CUSTOMER, CUSTOMER));
        verifyNoMoreInteractions(events);
        verifyLogged(AuditAction.CUSTOMER_CORRECTED);
    }

    @ParameterizedTest
    @EnumSource(CustomerChangeMode.class)
    void givesTheFirstCustomerAllPastWork(CustomerChangeMode mode) {
        serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ID, givenTo(CUSTOMER, mode));

        verify(events).publishEvent(new PastWorkReassigned(ME, ID, null, CUSTOMER));
    }

    /** Nothing would change, so nobody has a reason to refuse and no share link has to stop. */
    @ParameterizedTest
    @EnumSource(CustomerChangeMode.class)
    void changesNothingElseWhenTheCustomerIsTheSame(CustomerChangeMode mode) {
        when(customers.findAndLockShared(FORMER_CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));

        serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ownedVehicle(), givenTo(FORMER_CUSTOMER, mode));

        verify(events).publishEvent(new VehicleLocking(ME.shopId(), ID));
        verifyNoMoreInteractions(events);
    }

    /** Whoever books it holds the mechanic, and waits for the vehicle. */
    @Test
    void letsOthersLockPeopleBeforeItLocksACustomerOrTheVehicle() {
        serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ownedVehicle(), givenTo(CUSTOMER, CustomerChangeMode.TRANSFER));

        var order = inOrder(events, customers, vehicles);
        order.verify(events).publishEvent(new VehicleLocking(ME.shopId(), ID));
        order.verify(customers).findAndLockShared(CUSTOMER);
        order.verify(vehicles).findAndLock(ID);
    }

    @Test
    void writesNothingIfPastWorkMayNotChange() {
        doThrow(new ApiException(ErrorCode.FORBIDDEN)).when(events).publishEvent(any(PastWorkReassigned.class));

        assertRefused(
                ErrorCode.FORBIDDEN,
                () -> serviceAt(BEFORE_MIDNIGHT)
                        .changeCustomer(ME, ownedVehicle(), givenTo(CUSTOMER, CustomerChangeMode.CORRECTION)));

        verify(vehicles, never()).saveAndFlush(any());
        verifyNoInteractions(auditLog);
    }

    @Test
    void locksTheCustomerBeforeTheVehicle() {
        serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ID, givenTo(CUSTOMER, CustomerChangeMode.TRANSFER));

        var order = inOrder(customers, vehicles);
        order.verify(customers).findAndLockShared(CUSTOMER);
        order.verify(vehicles).findAndLock(ID);
    }

    @Test
    void givesNoVehicleAwayThatChangedMeanwhileOrToSomeoneUnknown() {
        var stale = new ChangeVehicleCustomerRequest(CUSTOMER, CustomerChangeMode.TRANSFER, 1);
        var toNobodyHere = givenTo(UUID.randomUUID(), CustomerChangeMode.TRANSFER);

        assertRefused(ErrorCode.STALE_VERSION, () -> serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ID, stale));
        assertRefused(
                ErrorCode.CUSTOMER_NOT_FOUND, () -> serviceAt(BEFORE_MIDNIGHT).changeCustomer(ME, ID, toNobodyHere));
        verify(vehicles, never()).saveAndFlush(any());
    }

    @Test
    void refusesALowerMileageWithoutAReason() {
        assertRefused(
                ErrorCode.MILEAGE_CONFLICT, () -> serviceAt(BEFORE_MIDNIGHT).update(OWNER, ID, driven(124_999, null)));
        // Otherwise a lower one could be typed in a second step.
        assertRefused(
                ErrorCode.MILEAGE_CONFLICT, () -> serviceAt(BEFORE_MIDNIGHT).update(OWNER, ID, driven(null, null)));
        verify(vehicles, never()).saveAndFlush(any());

        assertThat(serviceAt(BEFORE_MIDNIGHT)
                        .update(OWNER, ID, driven(125_000, null))
                        .mileageKm())
                .isEqualTo(125_000);
    }

    @Test
    void letsOnlyAnOwnerInsistOnALowerMileageAndKeepsTheReason() {
        UpdateVehicleRequest lower = driven(90_000, "Alt kilometraj la bord");
        assertRefused(ErrorCode.FORBIDDEN, () -> serviceAt(BEFORE_MIDNIGHT).update(ME, ID, lower));

        serviceAt(BEFORE_MIDNIGHT).update(OWNER, ID, lower);

        verify(auditLog)
                .recordMileageOverride(
                        eq(OWNER.userId()),
                        eq(AuditSubject.VEHICLE),
                        eq(ID),
                        argThat((VehicleDetails before) -> before.mileageKm() == 125_000),
                        argThat((VehicleDetails after) -> after.mileageKm() == 90_000),
                        eq("Alt kilometraj la bord"));
        verify(auditLog, never()).recordChange(any(), any(), any(), any(), any(), any());
    }

    @Test
    void takesAnyMileageWhileNoneIsKnown() {
        ReflectionTestUtils.setField(vehicles.findById(ID).orElseThrow(), "mileageKm", null);

        assertThat(serviceAt(BEFORE_MIDNIGHT).update(ME, ID, driven(5, null)).mileageKm())
                .isEqualTo(5);
    }

    @Test
    void ignoresAReasonThatIsNotNeeded() {
        serviceAt(BEFORE_MIDNIGHT).update(OWNER, ID, driven(130_000, "Alt kilometraj la bord"));

        verify(auditLog)
                .recordChange(
                        eq(OWNER.userId()), eq(AuditAction.UPDATED), eq(AuditSubject.VEHICLE), eq(ID), any(), any());
        verify(auditLog, never()).recordMileageOverride(any(), any(), any(), any(), any(), any());
    }

    @Test
    void findsTheVehicleThatHasAVin() {
        Vehicle known = vehicles.findById(ID).orElseThrow();
        when(vehicles.findByVin("UU1KSD0A658000001")).thenReturn(Optional.of(known));

        VinCheckResponse found = serviceAt(BEFORE_MIDNIGHT).checkVin(new VinCheckRequest("uu1 ksd-0a658000001"));

        assertThat(found)
                .isEqualTo(new VinCheckResponse(
                        "UU1KSD0A658000001", "Dacia", new VehicleSummary(ID, "CJ12STF", "Dacia", "Logan")));
        assertThat(serviceAt(BEFORE_MIDNIGHT).checkVin(new VinCheckRequest("99999999999999999")))
                .isEqualTo(new VinCheckResponse("99999999999999999", null, null));
    }

    @Test
    void locksTheVehicleBeforeItsRecordsAreDeleted() {
        serviceAt(BEFORE_MIDNIGHT).delete(ME, ID);

        var order = inOrder(vehicles, events);
        order.verify(events).publishEvent(new VehicleLocking(ME.shopId(), ID));
        order.verify(vehicles).findAndLock(ID);
        order.verify(events).publishEvent(new VehicleDeleted(ME.shopId(), ID));
        order.verify(vehicles).delete(any());
    }

    @Test
    void doesNotFindAVehicleThatIsNotInTheShop() {
        UUID other = UUID.randomUUID();

        assertRefused(
                ErrorCode.VEHICLE_NOT_FOUND, () -> serviceAt(BEFORE_MIDNIGHT).get(other));
        assertRefused(
                ErrorCode.VEHICLE_NOT_FOUND, () -> serviceAt(BEFORE_MIDNIGHT).delete(ME, other));
        verify(events, never()).publishEvent(any(VehicleDeleted.class));
    }

    /** The maintenance goes by it. */
    @Test
    void announcesAMileageOnlyIfItIsAnotherOne() {
        serviceAt(BEFORE_MIDNIGHT).update(ME, ID, driven(125_000, null));
        verifyNoInteractions(events);

        ReflectionTestUtils.setField(vehicles.findById(ID).orElseThrow(), "version", 2);
        serviceAt(BEFORE_MIDNIGHT).update(ME, ID, driven(130_000, null));
        verify(events).publishEvent(new MileageTyped(ID));
    }

    private void verifyLogged(AuditAction action) {
        verify(auditLog).recordChange(eq(ME.userId()), eq(action), eq(AuditSubject.VEHICLE), eq(ID), any(), any());
    }

    private UUID ownedVehicle() {
        vehicles.findById(ID).orElseThrow().giveTo(FORMER_CUSTOMER);
        return ID;
    }

    private static ChangeVehicleCustomerRequest givenTo(UUID customer, CustomerChangeMode mode) {
        return new ChangeVehicleCustomerRequest(customer, mode, 2);
    }

    private VehicleService serviceAt(Instant now) {
        return new VehicleService(
                vehicles,
                queries,
                customers,
                shops,
                WithoutKeys.requestKeys(),
                auditLog,
                events,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private static CreateVehicleRequest ofYear(Integer year) {
        return new CreateVehicleRequest(
                "CJ 12 STF", null, "Dacia", "Logan", year, null, null, null, 125_000, null, null, null, null, null);
    }

    private static CreateVehicleRequest ownedBy(UUID customer) {
        return new CreateVehicleRequest(
                "CJ 12 STF", null, "Dacia", "Logan", null, null, null, null, null, null, null, null, null, customer);
    }

    private static UpdateVehicleRequest driven(Integer mileageKm, String reason) {
        return new UpdateVehicleRequest(
                "CJ 12 STF",
                null,
                "Dacia",
                "Logan",
                2014,
                null,
                null,
                null,
                mileageKm,
                null,
                null,
                null,
                null,
                reason,
                2);
    }

    private static UpdateVehicleRequest change(int year, int version) {
        return new UpdateVehicleRequest(
                "CJ 12 STF",
                null,
                "Dacia",
                "Logan",
                year,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                version);
    }

    private static void assertYearRefused(Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("year", FieldErrorCode.OUT_OF_RANGE)));
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
