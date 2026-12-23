package com.carservice.servicerecord;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.UserRepository;
import com.carservice.vehicle.VehicleDeleted;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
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
    private final Clock clock;

    ServiceRecordService(
            ServiceRecordRepository records,
            ServiceRecordQueries queries,
            VehicleRepository vehicles,
            UserRepository users,
            ShopRepository shops,
            Clock clock) {
        this.records = records;
        this.queries = queries;
        this.vehicles = vehicles;
        this.users = users;
        this.shops = shops;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<ServiceRecordResponse> list(ServiceRecordFilter filter, Pageable page) {
        if (filter.from() != null && filter.to() != null && filter.to().isBefore(filter.from())) {
            throw ApiException.invalidField("to", FieldErrorCode.OUT_OF_RANGE);
        }
        return PageResponse.from(queries.findAll(filter, page));
    }

    @Transactional(readOnly = true)
    ServiceRecordResponse get(UUID id) {
        return queries.find(id).orElseThrow(ServiceRecordService::notFound);
    }

    @Transactional
    ServiceRecordResponse create(SignedInUser me, CreateServiceRecordRequest request) {
        requirePossibleDay(me, request.serviceDate());
        requireOwnerToName(me, request.mechanicId(), me.userId());
        vehicles.findAndLockShared(request.vehicleId())
                .orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        requireColleague(request.mechanicId());
        ServiceRecord record = new ServiceRecord(request.vehicleId(), request.details());
        return get(records.saveAndFlush(record).getId());
    }

    @Transactional
    ServiceRecordResponse update(SignedInUser me, UUID id, UpdateServiceRecordRequest request) {
        requirePossibleDay(me, request.serviceDate());
        ServiceRecord record = records.findById(id).orElseThrow(ServiceRecordService::notFound);
        record.requireVersion(request.version());
        requireOwnerToName(me, request.mechanicId(), record.getMechanicId());
        // A colleague who has left may stay on the record, but cannot be put on it.
        if (!request.mechanicId().equals(record.getMechanicId())) {
            requireColleague(request.mechanicId());
        }
        record.updateDetails(request.details());
        records.saveAndFlush(record);
        return get(id);
    }

    /** Locked first, so that a second deletion waits and then finds nothing, instead of failing on the version. */
    @Transactional
    void delete(UUID id) {
        records.delete(records.findAndLock(id).orElseThrow(ServiceRecordService::notFound));
    }

    /** Part of the transaction that deletes the vehicle, which it has already locked. */
    @EventListener
    void deleteAllOf(VehicleDeleted event) {
        records.deleteAllOfVehicle(event.vehicleId());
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
