package com.carservice.servicerecord;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.time.Days;
import com.carservice.shop.ShopCurrencyChanging;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.UserRepository;
import com.carservice.vehicle.PastWorkReassigned;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleDeleted;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ServiceRecordService {

    /** Any earlier day is a slip, such as 0026 for 2026. */
    private static final LocalDate FIRST_DAY = LocalDate.of(1950, 1, 1);

    private final ServiceRecordRepository records;
    private final ServiceRecordQueries queries;
    private final VehicleRepository vehicles;
    private final UserRepository users;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final Clock clock;

    ServiceRecordService(
            ServiceRecordRepository records,
            ServiceRecordQueries queries,
            VehicleRepository vehicles,
            UserRepository users,
            ShopRepository shops,
            AuditLog auditLog,
            Clock clock) {
        this.records = records;
        this.queries = queries;
        this.vehicles = vehicles;
        this.users = users;
        this.shops = shops;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<ServiceRecordResponse> list(ServiceRecordFilter filter, Pageable page) {
        Days.requireInOrder(filter.from(), filter.to());
        return PageResponse.from(queries.findAll(filter, page));
    }

    @Transactional(readOnly = true)
    ServiceRecordResponse get(UUID id) {
        return queries.find(id).orElseThrow(ServiceRecordService::notFound);
    }

    @Transactional
    ServiceRecordResponse create(SignedInUser me, CreateServiceRecordRequest request) {
        // The first amount fixes the currency, so the currency must not change while it is being saved.
        shops.findAndLockShared(me.shopId()).orElseThrow();
        requirePossibleDay(me, request.serviceDate());
        requireOwnerToName(me, request.mechanicId(), me.userId());
        Vehicle vehicle = vehicles.findAndLock(request.vehicleId())
                .orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        requireColleague(request.mechanicId());
        ServiceRecord record =
                records.saveAndFlush(new ServiceRecord(vehicle.getId(), vehicle.getCustomerId(), request.details()));
        passMileageOn(record, vehicle);
        logChange(me, AuditAction.CREATED, record.getId(), null, record.details());
        return get(record.getId());
    }

    /** Locks the vehicle before it reads the record, as whoever deletes the vehicle or gives it away does. */
    @Transactional
    ServiceRecordResponse update(SignedInUser me, UUID id, UpdateServiceRecordRequest request) {
        requirePossibleDay(me, request.serviceDate());
        Vehicle vehicle =
                records.findVehicleId(id).flatMap(vehicles::findAndLock).orElseThrow(ServiceRecordService::notFound);
        ServiceRecord record = records.findById(id).orElseThrow(ServiceRecordService::notFound);
        record.requireVersion(request.version());
        requireOwnerToName(me, request.mechanicId(), record.getMechanicId());
        // A colleague who has left may stay on the record, but cannot be put on it.
        if (!request.mechanicId().equals(record.getMechanicId())) {
            requireColleague(request.mechanicId());
        }
        WorkDetails before = record.details();
        record.updateDetails(request.details());
        records.saveAndFlush(record);
        if (record.getMileageKm() != before.mileageKm()
                || !record.getServiceDate().equals(before.serviceDate())) {
            passMileageOn(record, vehicle);
        }
        logChange(me, AuditAction.UPDATED, id, before, record.details());
        return get(id);
    }

    /** Locked first, so that a second deletion waits and then finds nothing, instead of failing on the version. */
    @Transactional
    void delete(SignedInUser me, UUID id) {
        ServiceRecord record = records.findAndLock(id).orElseThrow(ServiceRecordService::notFound);
        records.delete(record);
        logChange(me, AuditAction.DELETED, id, record.details(), null);
    }

    /** Part of the transaction that deletes the vehicle, which it has already locked. */
    @EventListener
    void deleteAllOf(VehicleDeleted event) {
        records.deleteAllOfVehicle(event.vehicleId());
    }

    /** Part of the transaction that gives the vehicle to someone else, which has already locked it. */
    @EventListener
    void nameTheRightCustomer(PastWorkReassigned event) {
        records.replaceCustomer(event.vehicleId(), event.from(), event.to());
    }

    @EventListener
    void keepTheCurrencyOfItsAmounts(ShopCurrencyChanging event) {
        if (records.existsBy()) {
            throw new ApiException(ErrorCode.CURRENCY_LOCKED);
        }
    }

    /** What was read on the newest visit is the last known mileage of the vehicle, which is locked by now. */
    private void passMileageOn(ServiceRecord saved, Vehicle vehicle) {
        boolean newest = records.findFirstByVehicleIdOrderByServiceDateDescIdDesc(vehicle.getId())
                .filter(record -> record.getId().equals(saved.getId()))
                .isPresent();
        if (newest) {
            vehicle.updateMileage(saved.getMileageKm());
        }
    }

    private void logChange(
            SignedInUser me, AuditAction action, UUID id, @Nullable WorkDetails before, @Nullable WorkDetails after) {
        auditLog.recordChange(me.userId(), action, AuditSubject.SERVICE_RECORD, id, before, after);
    }

    /** Owners type up the day's paper for everyone. Nobody else may say that someone else did the work. */
    private static void requireOwnerToName(SignedInUser me, UUID mechanicId, UUID expected) {
        if (me.role() != Role.OWNER && !mechanicId.equals(expected)) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
    }

    private void requireColleague(UUID id) {
        users.find(id).orElseThrow(() -> new ApiException(ErrorCode.USER_NOT_FOUND));
    }

    private void requirePossibleDay(SignedInUser me, LocalDate serviceDate) {
        if (serviceDate.isBefore(FIRST_DAY)) {
            throw ApiException.invalidField("serviceDate", FieldErrorCode.OUT_OF_RANGE);
        }
        LocalDate today = shops.findById(me.shopId()).orElseThrow().today(clock);
        if (serviceDate.isAfter(today)) {
            throw ApiException.invalidField("serviceDate", FieldErrorCode.IN_FUTURE);
        }
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.SERVICE_RECORD_NOT_FOUND);
    }
}
