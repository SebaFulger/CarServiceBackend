package com.carservice.maintenance;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.time.Days;
import com.carservice.jobtemplate.JobTemplateService;
import com.carservice.jobtemplate.MaintenanceInterval;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What people see and change of the maintenance of a vehicle. */
@Service
class MaintenanceService {

    private final MaintenanceRuleRepository rules;
    private final WorkTypeRepository types;
    private final JobTemplateService templates;
    private final VehicleRepository vehicles;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    MaintenanceService(
            MaintenanceRuleRepository rules,
            WorkTypeRepository types,
            JobTemplateService templates,
            VehicleRepository vehicles,
            ShopRepository shops,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.rules = rules;
        this.types = types;
        this.templates = templates;
        this.vehicles = vehicles;
        this.shops = shops;
        this.auditLog = auditLog;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    MaintenancePlanResponse list(UUID vehicleId) {
        vehicles.findById(vehicleId).orElseThrow(MaintenanceService::noVehicle);
        return new MaintenancePlanResponse(rules.findAnswers(vehicleId, Limit.of(MaintenanceRules.MOST_OF_A_VEHICLE)));
    }

    @Transactional
    MaintenanceResponse set(SignedInUser me, UUID vehicleId, UUID jobTemplateId, SetMaintenanceRequest request) {
        requirePossibleDay(me, request);
        lockVehicle(vehicleId);
        MaintenanceInterval ofTemplate = Optional.ofNullable(
                        templates.findAndLockIntervals(List.of(jobTemplateId)).get(jobTemplateId))
                .orElseThrow(() -> new ApiException(ErrorCode.JOB_TEMPLATE_NOT_FOUND));
        MaintenanceRule known = rules.findAndLock(vehicleId, jobTemplateId).orElse(null);
        requireSameVersion(known, request.version());
        WorkType elsewhere = types.findByVehicleIdAndJobTemplateIdAndServiceRecordIdIsNull(vehicleId, jobTemplateId)
                .orElse(null);
        MaintenanceDetails before =
                known == null ? null : MaintenanceDetails.of(jobTemplateId, known.interval(), elsewhere);

        elsewhere = noteWorkElsewhere(vehicleId, jobTemplateId, elsewhere, request);
        MaintenanceRule rule = known == null ? new MaintenanceRule(vehicleId, jobTemplateId) : known;
        chooseInterval(rule, request.interval(), ofTemplate);
        WorkType last = types.findLast(vehicleId, List.of(jobTemplateId)).stream()
                .findFirst()
                .orElse(null);
        if (last != null) {
            rule.countFrom(last);
        } else if (known == null || !known.waitsForWork() || !known.hasOwnInterval()) {
            throw ApiException.invalidField("doneOn", FieldErrorCode.REQUIRED);
        }
        rules.saveAndFlush(rule);
        events.publishEvent(new MaintenanceSet(vehicleId, jobTemplateId));
        logChange(me, vehicleId, before, MaintenanceDetails.of(jobTemplateId, rule.interval(), elsewhere));
        return rules.findAnswer(vehicleId, jobTemplateId);
    }

    /** What was done stays known. The next job of this type starts the rule again. */
    @Transactional
    void delete(SignedInUser me, UUID vehicleId, UUID jobTemplateId) {
        lockVehicle(vehicleId);
        MaintenanceRule rule = rules.findAndLock(vehicleId, jobTemplateId)
                .orElseThrow(() -> new ApiException(ErrorCode.MAINTENANCE_NOT_FOUND));
        rules.delete(rule);
        auditLog.recordChange(
                me.userId(),
                AuditAction.UPDATED,
                AuditSubject.VEHICLE,
                vehicleId,
                MaintenanceDetails.of(jobTemplateId, rule.interval(), null),
                null);
    }

    /** Like every other field, the day is cleared if it is left out. */
    private @Nullable WorkType noteWorkElsewhere(
            UUID vehicleId, UUID jobTemplateId, @Nullable WorkType known, SetMaintenanceRequest request) {
        if (request.doneOn() == null) {
            if (known != null) {
                types.delete(known);
            }
            return null;
        }
        WorkType work = known == null ? new WorkType(vehicleId, jobTemplateId, null) : known;
        work.markDone(request.doneOn(), request.doneKm());
        return types.save(work);
    }

    private static void chooseInterval(MaintenanceRule rule, MaintenanceInterval sent, MaintenanceInterval ofTemplate) {
        if (!sent.equals(MaintenanceInterval.NONE)) {
            rule.keepOwn(sent);
        } else if (!ofTemplate.equals(MaintenanceInterval.NONE)) {
            rule.followTemplate(ofTemplate);
        } else {
            throw ApiException.invalidField("intervalKm", FieldErrorCode.REQUIRED);
        }
    }

    private void requirePossibleDay(SignedInUser me, SetMaintenanceRequest request) {
        if (request.doneOn() != null) {
            Days.requireNotAfter(shops.findById(me.shopId()).orElseThrow().today(clock), request.doneOn(), "doneOn");
        } else if (request.doneKm() != null) {
            throw ApiException.invalidField("doneOn", FieldErrorCode.REQUIRED);
        }
    }

    /** Also if somebody has stopped it meanwhile, or has been the first to set it. */
    private static void requireSameVersion(@Nullable MaintenanceRule known, @Nullable Integer basedOn) {
        if (!Objects.equals(known == null ? null : known.getVersion(), basedOn)) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
    }

    private void logChange(
            SignedInUser me, UUID vehicleId, @Nullable MaintenanceDetails before, MaintenanceDetails after) {
        if (!after.equals(before)) {
            auditLog.recordChange(
                    me.userId(),
                    AuditAction.UPDATED,
                    AuditSubject.VEHICLE,
                    vehicleId,
                    before == null ? null : before.withoutType(),
                    after);
        }
    }

    private void lockVehicle(UUID id) {
        vehicles.findAndLock(id).orElseThrow(MaintenanceService::noVehicle);
    }

    private static ApiException noVehicle() {
        return new ApiException(ErrorCode.VEHICLE_NOT_FOUND);
    }
}
