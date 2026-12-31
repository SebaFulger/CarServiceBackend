package com.carservice.appointment;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.Vehicle;
import java.time.Clock;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What becomes of an appointment when its job is saved. A job is never refused because of the calendar: it may come from a
 * phone that had no signal, hours after somebody has moved or cancelled the appointment.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class AppointmentsOfJobs {

    private final AppointmentRepository appointments;
    private final BusyMechanics mechanics;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final Clock clock;

    AppointmentsOfJobs(
            AppointmentRepository appointments,
            BusyMechanics mechanics,
            ShopRepository shops,
            AuditLog auditLog,
            Clock clock) {
        this.appointments = appointments;
        this.mechanics = mechanics;
        this.shops = shops;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /** Before the caller locks the vehicle, and after the shop. */
    public void prepareToStart(UUID appointmentId) {
        mechanics.lockThatOf(appointmentId);
    }

    /**
     * After the job is saved.
     *
     * @param vehicle of the job, which the caller has locked
     */
    public void start(SignedInUser me, UUID appointmentId, UUID serviceRecordId, Vehicle vehicle, boolean finished) {
        Appointment appointment = appointments
                .findAndLock(appointmentId)
                .orElseThrow(() -> new ApiException(ErrorCode.APPOINTMENT_NOT_FOUND));
        // Held already, unless it was given to somebody else at this very moment. The vehicle came first then, which
        // only
        // a third request about the same vehicle could run into.
        mechanics.lockThatOf(appointmentId);
        AppointmentDetails before = appointment.details(zoneOf(me));
        if (before.vehicleId() != null && !before.vehicleId().equals(vehicle.getId())) {
            throw ApiException.invalidField("appointmentId", FieldErrorCode.INVALID_VALUE);
        }
        AppointmentDetails ofVehicle =
                before.vehicleId() == null ? before.withVehicle(vehicle.getId(), vehicle.getCustomerId()) : before;
        change(me, appointment, before, ofVehicle.withJob(serviceRecordId, statusOnceStarted(before, finished)));
    }

    /** When a job that was open is finished. Its hour is free then, so nobody has to be locked. */
    public void finish(SignedInUser me, UUID serviceRecordId) {
        appointments.findAndLockByServiceRecord(serviceRecordId).ifPresent(appointment -> {
            AppointmentDetails before = appointment.details(zoneOf(me));
            change(me, appointment, before, before.withJob(serviceRecordId, AppointmentStatus.DONE));
        });
    }

    /** Before the caller locks the vehicle. */
    public void prepareToForget(UUID serviceRecordId) {
        mechanics.lockThatOfServiceRecord(serviceRecordId);
    }

    /** When a job is deleted. The appointment stays as it is, and another job can come of it. */
    public void forget(UUID serviceRecordId) {
        appointments.forgetServiceRecord(serviceRecordId, clock.instant());
    }

    /** One that was only asked for stays so: to keep the mechanic busy could be refused. */
    private static AppointmentStatus statusOnceStarted(AppointmentDetails before, boolean finished) {
        if (finished) {
            return AppointmentStatus.DONE;
        }
        return before.status() == AppointmentStatus.CONFIRMED ? AppointmentStatus.IN_SHOP : before.status();
    }

    private void change(SignedInUser me, Appointment appointment, AppointmentDetails before, AppointmentDetails after) {
        appointment.change(after, zoneOf(me));
        appointments.saveAndFlush(appointment);
        auditLog.recordChange(
                me.userId(), AuditAction.UPDATED, AuditSubject.APPOINTMENT, appointment.getId(), before, after);
    }

    private ZoneId zoneOf(SignedInUser me) {
        return shops.findById(me.shopId()).orElseThrow().getTimeZone();
    }
}
