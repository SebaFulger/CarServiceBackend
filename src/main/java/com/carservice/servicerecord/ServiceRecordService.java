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
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ServiceRecordService {

    /** Any earlier day is a slip, such as 0026 for 2026. */
    private static final LocalDate FIRST_DAY = LocalDate.of(1950, 1, 1);

    /** What the column holds. Only reached with more than one line, or with a large quantity. */
    private static final BigDecimal LARGEST_TOTAL = new BigDecimal("9999999999.99");

    private final ServiceRecordRepository records;
    private final WorkLineRepository lines;
    private final ServiceRecordQueries queries;
    private final VehicleRepository vehicles;
    private final UserRepository users;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final Clock clock;

    ServiceRecordService(
            ServiceRecordRepository records,
            WorkLineRepository lines,
            ServiceRecordQueries queries,
            VehicleRepository vehicles,
            UserRepository users,
            ShopRepository shops,
            AuditLog auditLog,
            Clock clock) {
        this.records = records;
        this.lines = lines;
        this.queries = queries;
        this.vehicles = vehicles;
        this.users = users;
        this.shops = shops;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<ServiceRecordItem> list(ServiceRecordFilter filter, Pageable page) {
        Days.requireInOrder(filter.from(), filter.to());
        return PageResponse.from(queries.findAll(filter, page));
    }

    /** With one view of the database, or the total could be from before a change and the lines from after it. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ServiceRecordResponse get(UUID id) {
        ServiceRecordItem record = queries.find(id).orElseThrow(ServiceRecordService::notFound);
        return ServiceRecordResponse.from(record, lines.findWithTotals(id));
    }

    @Transactional
    ServiceRecordResponse create(SignedInUser me, CreateServiceRecordRequest request) {
        // The first amount fixes the currency, so the currency must not change while it is being saved.
        shops.findAndLockShared(me.shopId()).orElseThrow();
        WorkDetails details = request.details();
        requirePossibleDay(me, details.serviceDate());
        requirePossibleTotal(details);
        requireOwnerToName(me, details.mechanicId(), me.userId());
        requireOwnerToInvoice(me, details);
        Vehicle vehicle = vehicles.findAndLock(request.vehicleId())
                .orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        requireColleague(details.mechanicId());
        ServiceRecord record =
                records.saveAndFlush(new ServiceRecord(vehicle.getId(), vehicle.getCustomerId(), details));
        addLines(record.getId(), details.lines());
        passMileageOn(record, vehicle);
        logChange(me, AuditAction.CREATED, record.getId(), null, details);
        return get(record.getId());
    }

    /** Locks the vehicle before it reads the record, as whoever deletes the vehicle or gives it away does. */
    @Transactional
    ServiceRecordResponse update(SignedInUser me, UUID id, UpdateServiceRecordRequest request) {
        WorkDetails after = request.details();
        requirePossibleDay(me, after.serviceDate());
        requirePossibleTotal(after);
        Vehicle vehicle =
                records.findVehicleId(id).flatMap(vehicles::findAndLock).orElseThrow(ServiceRecordService::notFound);
        ServiceRecord record = records.findById(id).orElseThrow(ServiceRecordService::notFound);
        record.requireVersion(request.version());
        WorkDetails before = record.details(linesOf(id));
        requireOwnerToName(me, after.mechanicId(), before.mechanicId());
        requireOwnerToInvoice(me, before);
        requireOwnerToInvoice(me, after);
        // A colleague who has left may stay on the record, but cannot be put on it.
        if (!after.mechanicId().equals(before.mechanicId())) {
            requireColleague(after.mechanicId());
        }
        if (!after.equals(before)) {
            record.updateDetails(after, clock.instant());
            records.saveAndFlush(record);
            if (!after.lines().equals(before.lines())) {
                lines.deleteAllOf(id);
                addLines(id, after.lines());
            }
            if (after.mileageKm() != before.mileageKm() || !after.serviceDate().equals(before.serviceDate())) {
                passMileageOn(record, vehicle);
            }
            logChange(me, AuditAction.UPDATED, id, before, after);
        }
        return get(id);
    }

    /** Locked first, so that a second deletion waits and then finds nothing, instead of failing on the version. */
    @Transactional
    void delete(SignedInUser me, UUID id) {
        ServiceRecord record = records.findAndLock(id).orElseThrow(ServiceRecordService::notFound);
        logChange(me, AuditAction.DELETED, id, record.details(linesOf(id)), null);
        records.delete(record);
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

    private void addLines(UUID id, List<LineDetails> added) {
        lines.saveAll(IntStream.range(0, added.size())
                .mapToObj(position -> new WorkLine(id, position, added.get(position)))
                .toList());
    }

    private List<LineDetails> linesOf(UUID id) {
        return lines.findByServiceRecordIdOrderByPosition(id).stream()
                .map(WorkLine::details)
                .toList();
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

    /** An invoice is out of the shop, so nobody else may change what it says, or say that there is one. */
    private static void requireOwnerToInvoice(SignedInUser me, WorkDetails work) {
        if (me.role() != Role.OWNER && work.status() == ServiceRecordStatus.INVOICED) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
    }

    private static void requirePossibleTotal(WorkDetails work) {
        if (work.total().compareTo(LARGEST_TOTAL) > 0) {
            throw ApiException.invalidField("lines", FieldErrorCode.OUT_OF_RANGE);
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
