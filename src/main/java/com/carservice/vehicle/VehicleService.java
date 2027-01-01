package com.carservice.vehicle;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.customer.CustomerRepository;
import com.carservice.requestkey.KeyedOperation;
import com.carservice.requestkey.RequestKeys;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class VehicleService {

    private final VehicleRepository vehicles;
    private final VehicleQueries queries;
    private final CustomerRepository customers;
    private final ShopRepository shops;
    private final RequestKeys requestKeys;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    VehicleService(
            VehicleRepository vehicles,
            VehicleQueries queries,
            CustomerRepository customers,
            ShopRepository shops,
            RequestKeys requestKeys,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.vehicles = vehicles;
        this.queries = queries;
        this.customers = customers;
        this.shops = shops;
        this.requestKeys = requestKeys;
        this.auditLog = auditLog;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<VehicleResponse> list(@Nullable String text, @Nullable UUID customerId, Pageable page) {
        return PageResponse.from(queries.findAll(text, customerId, page));
    }

    @Transactional(readOnly = true)
    VehicleResponse get(UUID id) {
        return queries.find(id).orElseThrow(VehicleService::notFound);
    }

    @Transactional(readOnly = true)
    VinCheckResponse checkVin(VinCheckRequest request) {
        String vin = VehicleIdentifiers.normaliseVin(request.vin());
        return new VinCheckResponse(
                vin,
                Manufacturers.brandOf(vin).orElse(null),
                vehicles.findByVin(vin).map(VehicleSummary::from).orElse(null));
    }

    @Transactional
    VehicleResponse create(SignedInUser me, @Nullable UUID requestKey, CreateVehicleRequest request) {
        return get(requestKeys.once(me, requestKey, KeyedOperation.CREATE_VEHICLE, () -> add(me, request)));
    }

    private UUID add(SignedInUser me, CreateVehicleRequest request) {
        requirePossibleYear(me, request.year());
        requireCustomer(request.customerId());
        Vehicle vehicle = vehicles.saveAndFlush(new Vehicle(request.details()));
        logChange(me, AuditAction.CREATED, vehicle.getId(), null, vehicle.details());
        return vehicle.getId();
    }

    @Transactional
    VehicleResponse update(SignedInUser me, UUID id, UpdateVehicleRequest request) {
        requirePossibleYear(me, request.year());
        String overrideReason = request.mileageOverrideReason();
        if (overrideReason != null && me.role() != Role.OWNER) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        Vehicle vehicle = vehicles.findById(id).orElseThrow(VehicleService::notFound);
        vehicle.requireVersion(request.version());
        VehicleDetails before = vehicle.details();
        VehicleDetails after = request.details(before.customerId());
        // Leaving it out counts too, or two changes could do what one may not.
        boolean mileageGoesDown = vehicle.wouldLoseKilometres(after.mileageKm());
        if (mileageGoesDown && overrideReason == null) {
            throw ApiException.mileageConflict();
        }
        vehicle.updateDetails(after);
        vehicles.saveAndFlush(vehicle);
        if (!Objects.equals(before.mileageKm(), after.mileageKm())) {
            events.publishEvent(new MileageTyped(id));
        }
        if (mileageGoesDown) {
            auditLog.recordMileageOverride(me.userId(), AuditSubject.VEHICLE, id, before, after, overrideReason);
        } else {
            logChange(me, AuditAction.UPDATED, id, before, after);
        }
        return get(id);
    }

    /**
     * The customer is locked before the vehicle, as everywhere. Work that is being saved holds the vehicle, so it names
     * the customer from before or the new one, and is corrected with the rest.
     */
    @Transactional
    VehicleResponse changeCustomer(SignedInUser me, UUID id, ChangeVehicleCustomerRequest request) {
        events.publishEvent(new VehicleLocking(me.shopId(), id));
        requireCustomer(request.customerId());
        Vehicle vehicle = vehicles.findAndLock(id).orElseThrow(VehicleService::notFound);
        vehicle.requireVersion(request.version());
        VehicleDetails before = vehicle.details();
        boolean correction = request.mode() == CustomerChangeMode.CORRECTION;
        // The first customer of a vehicle gets the work from when nobody had written down whose it was.
        if ((correction || before.customerId() == null) && !Objects.equals(before.customerId(), request.customerId())) {
            events.publishEvent(new PastWorkReassigned(me, id, before.customerId(), request.customerId()));
        }
        vehicle.giveTo(request.customerId());
        vehicles.saveAndFlush(vehicle);
        if (!correction && !Objects.equals(before.customerId(), request.customerId())) {
            events.publishEvent(new VehicleTransferred(id));
        }
        AuditAction action = correction ? AuditAction.CUSTOMER_CORRECTED : AuditAction.CUSTOMER_CHANGED;
        logChange(me, action, id, before, vehicle.details());
        return get(id);
    }

    /**
     * Locks the vehicle before its records are deleted. Hibernate writes the vehicle last, and without the lock
     * someone could add a record in between that outlives its car.
     */
    @Transactional
    void delete(SignedInUser me, UUID id) {
        events.publishEvent(new VehicleLocking(me.shopId(), id));
        Vehicle vehicle = vehicles.findAndLock(id).orElseThrow(VehicleService::notFound);
        events.publishEvent(new VehicleDeleted(me.shopId(), id));
        vehicles.delete(vehicle);
        logChange(me, AuditAction.DELETED, id, vehicle.details(), null);
    }

    private void logChange(
            SignedInUser me,
            AuditAction action,
            UUID id,
            @Nullable VehicleDetails before,
            @Nullable VehicleDetails after) {
        auditLog.recordChange(me.userId(), action, AuditSubject.VEHICLE, id, before, after);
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

    /** Locked, so that the customer cannot be erased while they get a vehicle. */
    private void requireCustomer(@Nullable UUID id) {
        if (id != null) {
            customers.findAndLockShared(id).orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));
        }
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.VEHICLE_NOT_FOUND);
    }
}
