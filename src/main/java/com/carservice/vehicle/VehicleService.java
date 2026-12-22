package com.carservice.vehicle;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.search.TextSearch;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class VehicleService {

    private final VehicleRepository vehicles;
    private final ShopRepository shops;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    VehicleService(VehicleRepository vehicles, ShopRepository shops, ApplicationEventPublisher events, Clock clock) {
        this.vehicles = vehicles;
        this.shops = shops;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<VehicleResponse> list(@Nullable String text, Pageable page) {
        Specification<Vehicle> filter = (vehicle, query, cb) ->
                text == null ? cb.conjunction() : TextSearch.matches(cb, text, vehicle.get("searchText"));
        return PageResponse.from(vehicles.findAll(filter, page).map(VehicleResponse::from));
    }

    @Transactional(readOnly = true)
    VehicleResponse get(UUID id) {
        return VehicleResponse.from(find(id));
    }

    @Transactional
    VehicleResponse create(SignedInUser me, CreateVehicleRequest request) {
        requirePossibleYear(me, request.year());
        return VehicleResponse.from(vehicles.saveAndFlush(new Vehicle(request.details())));
    }

    @Transactional
    VehicleResponse update(SignedInUser me, UUID id, UpdateVehicleRequest request) {
        requirePossibleYear(me, request.year());
        Vehicle vehicle = find(id);
        vehicle.requireVersion(request.version());
        vehicle.updateDetails(request.details());
        return VehicleResponse.from(vehicles.saveAndFlush(vehicle));
    }

    /**
     * Locks the vehicle before its records are deleted. Hibernate writes the vehicle last, and without the lock
     * someone could add a record in between that outlives its car.
     */
    @Transactional
    void delete(UUID id) {
        Vehicle vehicle = vehicles.findAndLock(id).orElseThrow(VehicleService::notFound);
        events.publishEvent(new VehicleDeleted(id));
        vehicles.delete(vehicle);
    }

    /** New models are sold before their year begins. */
    private void requirePossibleYear(SignedInUser me, @Nullable Integer year) {
        if (year == null) {
            return;
        }
        int thisYear = shops.findById(me.shopId()).orElseThrow().today(clock).getYear();
        if (year > thisYear + 1) {
            throw ApiException.invalidField("year", FieldErrorCode.OUT_OF_RANGE);
        }
    }

    private Vehicle find(UUID id) {
        return vehicles.findById(id).orElseThrow(VehicleService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.VEHICLE_NOT_FOUND);
    }
}
