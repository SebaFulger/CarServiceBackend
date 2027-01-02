package com.carservice.maintenance;

import com.carservice.jobtemplate.JobTemplateDeleted;
import com.carservice.jobtemplate.JobTemplateService;
import com.carservice.jobtemplate.MaintenanceInterval;
import com.carservice.shop.ShopRepository;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Works out what a vehicle needs again, whenever something about its work changes (ADR 0022). The caller has locked the
 * vehicle, so two jobs at once see each other. After that the templates are locked, and then the rules, as everywhere.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class MaintenanceRules {

    /** No vehicle needs that many. With more, those that a change is not about keep their estimate. */
    public static final int MOST_OF_A_VEHICLE = 200;

    private final MaintenanceRuleRepository rules;
    private final WorkTypeRepository types;
    private final JobTemplateService templates;
    private final VehicleRepository vehicles;
    private final ShopRepository shops;
    private final Clock clock;

    MaintenanceRules(
            MaintenanceRuleRepository rules,
            WorkTypeRepository types,
            JobTemplateService templates,
            VehicleRepository vehicles,
            ShopRepository shops,
            Clock clock) {
        this.rules = rules;
        this.types = types;
        this.templates = templates;
        this.vehicles = vehicles;
        this.shops = shops;
        this.clock = clock;
    }

    /** Those of these types that exist, which stay until the transaction is over. */
    public Set<UUID> findAndLockTypes(Collection<UUID> jobTemplateIds) {
        return templates.findAndLockIntervals(jobTemplateIds).keySet();
    }

    /** After a job is saved. */
    public void save(WorkOnVehicle work, Driving driving) {
        Map<UUID, WorkType> known = byType(types.findByServiceRecordId(work.serviceRecordId()));
        known.values().stream()
                .filter(type -> !work.jobTemplateIds().contains(type.getJobTemplateId()))
                .forEach(types::delete);
        Set<UUID> finished = new HashSet<>();
        for (UUID id : work.jobTemplateIds()) {
            WorkType type = known.getOrDefault(id, new WorkType(work.vehicleId(), id, work.serviceRecordId()));
            if (work.finished() && !type.isDone()) {
                finished.add(id);
            }
            if (work.finished()) {
                type.markDone(work.day(), work.mileageKm());
            } else {
                type.markNotDone();
            }
            types.save(type);
        }
        Set<UUID> changed = new HashSet<>(known.keySet());
        changed.addAll(work.jobTemplateIds());
        renew(work.vehicleId(), changed, intervalsToStart(work, finished), driving);
    }

    /** After a job is deleted. */
    public void delete(UUID vehicleId, UUID serviceRecordId, Driving driving) {
        List<WorkType> deleted = types.findByServiceRecordId(serviceRecordId);
        deleted.forEach(WorkType::markNotDone);
        renew(vehicleId, byType(deleted).keySet(), Map.of(), driving);
    }

    /** After something else changes than a job. */
    public void renew(UUID vehicleId, Set<UUID> changed, Driving driving) {
        renew(vehicleId, changed, Map.of(), driving);
    }

    /** Part of the transaction that deletes the template, which it has already locked. */
    @EventListener
    void deleteAllOf(JobTemplateDeleted event) {
        rules.deleteAllOfTemplate(event.jobTemplateId());
    }

    /**
     * What is counted anew, with how often it comes back by now: work that has just been finished, unless something newer
     * is known. Editing a job that was finished before starts nothing, or it would bring back a rule that somebody stopped.
     */
    private Map<UUID, MaintenanceInterval> intervalsToStart(WorkOnVehicle work, Set<UUID> finished) {
        if (finished.isEmpty()) {
            return Map.of();
        }
        Set<UUID> newest = types.findLast(work.vehicleId(), finished).stream()
                .filter(last -> work.serviceRecordId().equals(last.getServiceRecordId()))
                .map(WorkType::getJobTemplateId)
                .collect(Collectors.toSet());
        return templates.findAndLockIntervals(newest);
    }

    /**
     * @param changed types whose work is not what it was
     * @param started those that begin anew
     */
    private void renew(UUID vehicleId, Set<UUID> changed, Map<UUID, MaintenanceInterval> started, Driving driving) {
        Map<UUID, MaintenanceRule> known = rules.findAndLock(vehicleId, changed, Limit.of(MOST_OF_A_VEHICLE)).stream()
                .collect(Collectors.toMap(MaintenanceRule::getJobTemplateId, Function.identity()));
        Map<UUID, MaintenanceRule> all = new HashMap<>(known);
        started.keySet().forEach(id -> all.computeIfAbsent(id, type -> new MaintenanceRule(vehicleId, type)));
        if (all.isEmpty()) {
            return;
        }
        Map<UUID, WorkType> last = byType(types.findLast(vehicleId, all.keySet()));
        Vehicle vehicle = vehicles.findById(vehicleId).orElseThrow();
        LocalDate today = shops.findById(vehicle.getShopId()).orElseThrow().today(clock);
        all.forEach((id, rule) -> {
            if (started.containsKey(id) && !rule.hasOwnInterval()) {
                rule.followTemplate(started.get(id));
            }
            if (last.containsKey(id) && !rule.interval().equals(MaintenanceInterval.NONE)) {
                rule.countFrom(last.get(id));
                rule.estimate(driving, vehicle.getMileageKm(), today);
                rules.save(rule);
            } else if (rule.hasOwnInterval()) {
                rule.waitForWork();
            } else if (known.containsKey(id)) {
                rules.delete(rule);
            }
        });
    }

    private static Map<UUID, WorkType> byType(List<WorkType> work) {
        return work.stream().collect(Collectors.toMap(WorkType::getJobTemplateId, Function.identity()));
    }
}
