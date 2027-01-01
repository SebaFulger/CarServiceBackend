package com.carservice.servicerecord;

import com.carservice.appointment.AppointmentsOfJobs;
import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.time.Days;
import com.carservice.jobtemplate.JobTemplateSummary;
import com.carservice.maintenance.WorkTypes;
import com.carservice.requestkey.KeyedOperation;
import com.carservice.requestkey.RequestKeys;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ServiceRecordService {

    /** What the column holds. Only reached with more than one line, or with a large quantity. */
    private static final BigDecimal LARGEST_TOTAL = new BigDecimal("9999999999.99");

    private final ServiceRecordRepository records;
    private final WorkLineRepository lines;
    private final WorkTypes types;
    private final MileageRule mileageRule;
    private final MaintenanceOfJobs maintenance;
    private final AppointmentsOfJobs appointments;
    private final ServiceRecordQueries queries;
    private final VehicleRepository vehicles;
    private final UserRepository users;
    private final ShopRepository shops;
    private final RequestKeys requestKeys;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ServiceRecordService(
            ServiceRecordRepository records,
            WorkLineRepository lines,
            WorkTypes types,
            MileageRule mileageRule,
            MaintenanceOfJobs maintenance,
            AppointmentsOfJobs appointments,
            ServiceRecordQueries queries,
            VehicleRepository vehicles,
            UserRepository users,
            ShopRepository shops,
            RequestKeys requestKeys,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.records = records;
        this.lines = lines;
        this.types = types;
        this.mileageRule = mileageRule;
        this.maintenance = maintenance;
        this.appointments = appointments;
        this.queries = queries;
        this.vehicles = vehicles;
        this.users = users;
        this.shops = shops;
        this.requestKeys = requestKeys;
        this.auditLog = auditLog;
        this.events = events;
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
        return ServiceRecordResponse.from(record, lines.findWithTotals(id), typesOf(id));
    }

    @Transactional
    ServiceRecordResponse create(SignedInUser me, @Nullable UUID requestKey, CreateServiceRecordRequest request) {
        return getLocked(
                requestKeys.once(me, requestKey, KeyedOperation.CREATE_SERVICE_RECORD, () -> add(me, request)));
    }

    private UUID add(SignedInUser me, CreateServiceRecordRequest request) {
        // The first amount fixes the currency, so the currency must not change while it is being saved.
        shops.findAndLockShared(me.shopId()).orElseThrow();
        WorkDetails sent = request.details();
        requirePossibleDay(me, sent.serviceDate());
        requirePossibleTotal(sent);
        requireOwnerToName(me, sent.mechanicId(), me.userId());
        requireOwnerToInvoice(me, sent);
        requireOwnerToOverride(me, request.mileageOverrideReason());
        if (request.appointmentId() != null) {
            appointments.prepareToStart(request.appointmentId());
        }
        Vehicle vehicle = vehicles.findAndLock(request.vehicleId())
                .orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        requireColleague(sent.mechanicId());
        WorkDetails details = sent.withTypes(maintenance.findAndLockTypes(request.jobTemplateIds()));
        String overrideReason = mileageRule.apply(vehicle, null, details, request.mileageOverrideReason());
        ServiceRecord record =
                records.saveAndFlush(new ServiceRecord(vehicle.getId(), vehicle.getCustomerId(), details));
        addLines(record.getId(), details.lines());
        maintenance.save(vehicle.getId(), record.getId(), details);
        logSave(me, AuditAction.CREATED, record.getId(), null, details, overrideReason);
        announceNewWork(me, record.getId(), details);
        if (request.appointmentId() != null) {
            appointments.start(
                    me,
                    request.appointmentId(),
                    record.getId(),
                    vehicle,
                    details.status().isFinished());
        }
        return record.getId();
    }

    @Transactional
    ServiceRecordResponse update(
            SignedInUser me, UUID id, @Nullable UUID requestKey, UpdateServiceRecordRequest request) {
        requestKeys.once(me, requestKey, KeyedOperation.UPDATE_SERVICE_RECORD, id, () -> change(me, id, request));
        return getLocked(id);
    }

    /** Locks the vehicle before it reads the record, as whoever deletes the vehicle or gives it away does. */
    private void change(SignedInUser me, UUID id, UpdateServiceRecordRequest request) {
        WorkDetails sent = request.details();
        requirePossibleDay(me, sent.serviceDate());
        requirePossibleTotal(sent);
        requireOwnerToOverride(me, request.mileageOverrideReason());
        Vehicle vehicle = lockVehicleOf(id);
        ServiceRecord record = records.findById(id).orElseThrow(ServiceRecordService::notFound);
        record.requireVersion(request.version());
        WorkDetails before = record.details(linesOf(id), idsOf(typesOf(id)));
        WorkDetails after = sent.withTypes(
                request.jobTemplateIds() == null
                        ? before.jobTemplateIds()
                        : maintenance.findAndLockTypes(request.jobTemplateIds()));
        requireOwnerToName(me, after.mechanicId(), before.mechanicId());
        requireOwnerToInvoice(me, before);
        requireOwnerToInvoice(me, after);
        // A colleague who has left may stay on the record, but cannot be put on it.
        if (!after.mechanicId().equals(before.mechanicId())) {
            requireColleague(after.mechanicId());
        }
        if (!after.equals(before)) {
            // Otherwise work that an owner has once insisted on could never be edited again by anyone else.
            boolean moved = after.mileageKm() != before.mileageKm()
                    || !after.serviceDate().equals(before.serviceDate());
            String overrideReason =
                    moved ? mileageRule.apply(vehicle, id, after, request.mileageOverrideReason()) : null;
            record.updateDetails(after, clock.instant());
            records.saveAndFlush(record);
            if (!after.lines().equals(before.lines())) {
                lines.deleteAllOf(id);
                addLines(id, after.lines());
            }
            maintenance.save(vehicle.getId(), id, after);
            logSave(me, AuditAction.UPDATED, id, before, after, overrideReason);
            if (!after.mechanicId().equals(before.mechanicId())) {
                announceNewWork(me, id, after);
            }
            if (after.status().isFinished() && !before.status().isFinished()) {
                appointments.finish(me, id);
            }
        }
    }

    /**
     * Within a transaction that writes. Whoever changes a job holds the lock on its vehicle, so total and lines belong
     * together here too, also in the answer to a repeated request, which has locked nothing yet.
     */
    private ServiceRecordResponse getLocked(UUID id) {
        lockVehicleOf(id);
        return get(id);
    }

    private Vehicle lockVehicleOf(UUID id) {
        return records.findVehicleId(id).flatMap(vehicles::findAndLock).orElseThrow(ServiceRecordService::notFound);
    }

    /**
     * Locked first, so that a second deletion waits and then finds nothing, instead of failing on the version. The
     * vehicle comes before the record, as everywhere, or an erasure and this could wait for each other.
     */
    @Transactional
    void delete(SignedInUser me, UUID id) {
        appointments.prepareToForget(id);
        Vehicle vehicle = lockVehicleOf(id);
        ServiceRecord record = records.findAndLock(id).orElseThrow(ServiceRecordService::notFound);
        events.publishEvent(new ServiceRecordDeleted(me.shopId(), id));
        WorkDetails deleted = record.details(linesOf(id), idsOf(typesOf(id)));
        auditLog.recordChange(me.userId(), AuditAction.DELETED, AuditSubject.SERVICE_RECORD, id, deleted, null);
        records.delete(record);
        maintenance.delete(vehicle.getId(), id);
        appointments.forget(id);
    }

    /** Part of the transaction that deletes the vehicle, which it has already locked. */
    @EventListener
    void deleteAllOf(VehicleDeleted event) {
        records.deleteAllOfVehicle(event.vehicleId());
    }

    /**
     * Part of the transaction that gives the vehicle to someone else, which has already locked it. So nobody can send an
     * invoice meanwhile. Leaving out only the invoiced work would hide that the bill still names the wrong customer.
     */
    @EventListener
    void nameTheRightCustomer(PastWorkReassigned event) {
        if (event.by().role() != Role.OWNER && records.existsInvoiced(event.vehicleId(), event.from())) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        records.replaceCustomer(event.vehicleId(), event.from(), event.to());
    }

    @EventListener
    void keepTheCurrencyOfItsAmounts(ShopCurrencyChanging event) {
        if (records.existsBy()) {
            throw new ApiException(ErrorCode.CURRENCY_LOCKED);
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

    private List<JobTemplateSummary> typesOf(UUID id) {
        return types.of(List.of(id)).getOrDefault(id, List.of());
    }

    private static Set<UUID> idsOf(List<JobTemplateSummary> types) {
        return types.stream().map(JobTemplateSummary::id).collect(Collectors.toSet());
    }

    /** Nobody has to be told what they have done themselves, or about paper that is typed up in the evening. */
    private void announceNewWork(SignedInUser me, UUID id, WorkDetails work) {
        boolean open = work.status() == ServiceRecordStatus.DRAFT || work.status() == ServiceRecordStatus.IN_PROGRESS;
        if (open && !work.mechanicId().equals(me.userId())) {
            events.publishEvent(new WorkAssigned(me.shopId(), id, work.mechanicId()));
        }
    }

    /** One entry for each change: an override has its own, with the reason. */
    private void logSave(
            SignedInUser me,
            AuditAction action,
            UUID id,
            @Nullable WorkDetails before,
            WorkDetails after,
            @Nullable String overrideReason) {
        if (overrideReason == null) {
            auditLog.recordChange(me.userId(), action, AuditSubject.SERVICE_RECORD, id, before, after);
        } else {
            auditLog.recordMileageOverride(me.userId(), AuditSubject.SERVICE_RECORD, id, before, after, overrideReason);
        }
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

    private static void requireOwnerToOverride(SignedInUser me, @Nullable String reason) {
        if (me.role() != Role.OWNER && reason != null) {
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
        LocalDate today = shops.findById(me.shopId()).orElseThrow().today(clock);
        Days.requireNotAfter(today, serviceDate, "serviceDate");
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.SERVICE_RECORD_NOT_FOUND);
    }
}
