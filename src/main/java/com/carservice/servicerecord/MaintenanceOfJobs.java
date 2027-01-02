package com.carservice.servicerecord;

import com.carservice.maintenance.Driving;
import com.carservice.maintenance.MaintenanceRules;
import com.carservice.maintenance.MaintenanceSet;
import com.carservice.maintenance.WorkOnVehicle;
import com.carservice.vehicle.MileageTyped;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/** Tells the maintenance of a vehicle what its jobs say. The caller has locked the vehicle. */
@Component
class MaintenanceOfJobs {

    /** More than one a week for the two years that count. */
    private static final Limit READINGS = Limit.of(500);

    private final MaintenanceRules rules;
    private final ServiceRecordRepository records;

    MaintenanceOfJobs(MaintenanceRules rules, ServiceRecordRepository records) {
        this.rules = rules;
        this.records = records;
    }

    /** Those that exist in the shop. The others are left out, so that no job is lost over a template that is gone. */
    Set<UUID> findAndLockTypes(@Nullable List<UUID> jobTemplateIds) {
        return jobTemplateIds == null ? Set.of() : rules.findAndLockTypes(jobTemplateIds);
    }

    void save(UUID vehicleId, UUID id, WorkDetails work) {
        var onVehicle = new WorkOnVehicle(
                vehicleId, id, work.jobTemplateIds(), work.status().isFinished(), work.serviceDate(), work.mileageKm());
        rules.save(onVehicle, drivingOf(vehicleId));
    }

    void delete(UUID vehicleId, UUID id) {
        rules.delete(vehicleId, id, drivingOf(vehicleId));
    }

    @EventListener
    void renew(MileageTyped event) {
        rules.renew(event.vehicleId(), Set.of(), drivingOf(event.vehicleId()));
    }

    @EventListener
    void renew(MaintenanceSet event) {
        rules.renew(event.vehicleId(), Set.of(event.jobTemplateId()), drivingOf(event.vehicleId()));
    }

    private Driving drivingOf(UUID vehicleId) {
        return DrivingHistory.of(records.findReadings(vehicleId, READINGS));
    }
}
