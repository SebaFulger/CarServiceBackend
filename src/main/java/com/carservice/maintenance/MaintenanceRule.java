package com.carservice.maintenance;

import com.carservice.jobtemplate.MaintenanceInterval;
import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * What a vehicle needs again. Worked out from {@link WorkType}, so it can go and come back. The database adds up when it is
 * due. Whoever writes it holds the lock on the vehicle.
 */
@Entity
@Table(name = "maintenance_rules")
class MaintenanceRule extends BusinessEntity {

    @Column(updatable = false)
    private UUID vehicleId;

    @Column(updatable = false)
    private UUID jobTemplateId;

    private Integer intervalKm;
    private Integer intervalMonths;
    private boolean ownInterval;
    /** Empty if no work of this type is left. The vehicle keeps its own interval for the next one. */
    private LocalDate lastDoneOn;

    private Integer lastDoneKm;

    /** When the vehicle reaches the kilometres, or did. */
    private LocalDate estimatedOn;

    /** Computed by the database from the columns above, as are the next two. Only for queries. */
    @Column(insertable = false, updatable = false)
    private Integer nextDueKm;

    @Column(insertable = false, updatable = false)
    private LocalDate nextDueOn;

    @Column(insertable = false, updatable = false)
    private LocalDate dueOn;

    protected MaintenanceRule() {}

    MaintenanceRule(UUID vehicleId, UUID jobTemplateId) {
        this.vehicleId = vehicleId;
        this.jobTemplateId = jobTemplateId;
    }

    void followTemplate(MaintenanceInterval interval) {
        setInterval(interval, false);
    }

    void keepOwn(MaintenanceInterval interval) {
        setInterval(interval, true);
    }

    private void setInterval(MaintenanceInterval interval, boolean own) {
        if (!interval.equals(interval())) {
            this.estimatedOn = null;
        }
        this.intervalKm = interval.intervalKm();
        this.intervalMonths = interval.intervalMonths();
        this.ownInterval = own;
    }

    void countFrom(WorkType work) {
        if (!work.getDoneOn().equals(lastDoneOn) || !Objects.equals(work.getDoneKm(), lastDoneKm)) {
            this.estimatedOn = null;
        }
        this.lastDoneOn = work.getDoneOn();
        this.lastDoneKm = work.getDoneKm();
    }

    /** Nothing is due until there is work to count from. */
    void waitForWork() {
        this.lastDoneOn = null;
        this.lastDoneKm = null;
        this.estimatedOn = null;
    }

    boolean waitsForWork() {
        return lastDoneOn == null;
    }

    /**
     * Once the vehicle has gone past the kilometres, the day only moves back: nobody is told that there is time left.
     *
     * @param vehicleKm the last known mileage, which can be newer than the last job
     */
    void estimate(Driving driving, @Nullable Integer vehicleKm, LocalDate today) {
        if (intervalKm == null || lastDoneKm == null) {
            this.estimatedOn = null;
            return;
        }
        int limit = lastDoneKm + intervalKm;
        var lastDone = new Reading(lastDoneOn, lastDoneKm);
        LocalDate byDriving = driving.dayOf(limit, lastDone).orElse(null);
        boolean reached = vehicleKm != null && vehicleKm >= limit && driving.hasTheOdometerOf(lastDone, vehicleKm);
        this.estimatedOn = reached ? earliest(byDriving, estimatedOn, today) : byDriving;
    }

    private static LocalDate earliest(@Nullable LocalDate byDriving, @Nullable LocalDate knownBefore, LocalDate today) {
        return Stream.of(byDriving, knownBefore)
                .filter(day -> day != null && day.isBefore(today))
                .min(LocalDate::compareTo)
                .orElse(today);
    }

    MaintenanceInterval interval() {
        return new MaintenanceInterval(intervalKm, intervalMonths);
    }

    UUID getJobTemplateId() {
        return jobTemplateId;
    }

    boolean hasOwnInterval() {
        return ownInterval;
    }
}
