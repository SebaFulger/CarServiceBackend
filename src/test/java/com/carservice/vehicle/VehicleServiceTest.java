package com.carservice.vehicle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

class VehicleServiceTest {

    private static final UUID ID = UUID.randomUUID();
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);

    /** The last evening of 2026 in Romania, and the first minutes of 2027 there while UTC is still in 2026. */
    private static final Instant BEFORE_MIDNIGHT = Instant.parse("2026-12-31T21:59:00Z");

    private static final Instant AFTER_MIDNIGHT = Instant.parse("2026-12-31T22:01:00Z");

    private final VehicleRepository vehicles = mock();
    private final ShopRepository shops = mock();
    private final ApplicationEventPublisher events = mock();

    @BeforeEach
    void storeVehicle() {
        Vehicle vehicle = new Vehicle(new VehicleDetails("cj 12 stf", null, "Dacia", "Logan", 2014, null, null));
        ReflectionTestUtils.setField(vehicle, "id", ID);
        ReflectionTestUtils.setField(vehicle, "version", 2);
        when(shops.findById(ME.shopId())).thenReturn(Optional.of(new Shop(ME.shopId(), "Atelier Nord", Language.RO)));
        when(vehicles.findById(ID)).thenReturn(Optional.of(vehicle));
        when(vehicles.findAndLock(ID)).thenReturn(Optional.of(vehicle));
        when(vehicles.saveAndFlush(any())).thenAnswer(call -> {
            Vehicle saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "version", 0);
            return saved;
        });
    }

    @Test
    void acceptsAYearUpToTheNextOne() {
        assertThat(serviceAt(BEFORE_MIDNIGHT).create(ME, ofYear(2027)).year()).isEqualTo(2027);
        assertThat(serviceAt(BEFORE_MIDNIGHT).create(ME, ofYear(null)).year()).isNull();
    }

    @Test
    void judgesTheYearByTheCalendarOfTheShop() {
        assertYearRefused(() -> serviceAt(BEFORE_MIDNIGHT).create(ME, ofYear(2028)));

        assertThat(serviceAt(AFTER_MIDNIGHT).create(ME, ofYear(2028)).year()).isEqualTo(2028);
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
    void locksTheVehicleBeforeItsRecordsAreDeleted() {
        serviceAt(BEFORE_MIDNIGHT).delete(ME, ID);

        var order = inOrder(vehicles, events);
        order.verify(vehicles).findAndLock(ID);
        order.verify(events).publishEvent(new VehicleDeleted(ID));
        order.verify(vehicles).delete(any());
    }

    @Test
    void doesNotFindAVehicleThatIsNotInTheShop() {
        UUID other = UUID.randomUUID();

        assertRefused(
                ErrorCode.VEHICLE_NOT_FOUND, () -> serviceAt(BEFORE_MIDNIGHT).get(other));
        assertRefused(
                ErrorCode.VEHICLE_NOT_FOUND, () -> serviceAt(BEFORE_MIDNIGHT).delete(ME, other));
        verify(events, never()).publishEvent(any());
    }

    private VehicleService serviceAt(Instant now) {
        return new VehicleService(vehicles, shops, mock(), events, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static CreateVehicleRequest ofYear(Integer year) {
        return new CreateVehicleRequest("CJ 12 STF", null, "Dacia", "Logan", year, null, null);
    }

    private static UpdateVehicleRequest change(int year, int version) {
        return new UpdateVehicleRequest("CJ 12 STF", null, "Dacia", "Logan", year, null, null, version);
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
