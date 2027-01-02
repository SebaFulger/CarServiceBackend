package com.carservice.appointment;

import com.carservice.shop.ShopRepository;
import com.carservice.vehicle.VehicleLocking;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Locks the colleagues whose hours a transaction is about to touch. PostgreSQL compares a row that keeps somebody busy
 * with the others of that person each time it is written, whatever has changed in it, and waits for those that are not
 * committed yet. Two transactions that wait for each other there end as a deadlock (ADR 0026).
 *
 * <p>The order of locks is shop, user, customer, vehicle, appointment, so this comes before the vehicle is locked.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class BusyMechanics {

    private final AppointmentRepository appointments;
    private final ShopRepository shops;

    BusyMechanics(AppointmentRepository appointments, ShopRepository shops) {
        this.appointments = appointments;
        this.shops = shops;
    }

    /** Before a customer is erased, and after the shop was locked if that is needed. */
    public void lockThoseOfCustomer(UUID customerId) {
        appointments.lockMechanicsOfCustomer(customerId);
    }

    /** Of several colleagues the owner may be one, and an erasure locks the owner first. Behind the shop they take turns. */
    @EventListener
    void lockThoseOfVehicle(VehicleLocking event) {
        shops.findAndLockShared(event.shopId()).orElseThrow();
        appointments.lockMechanicsOfVehicle(event.vehicleId());
    }

    void lockThatOf(UUID appointmentId) {
        appointments.lockMechanicsOf(appointmentId);
    }

    void lockThatOfServiceRecord(UUID serviceRecordId) {
        appointments.lockMechanicsOfServiceRecord(serviceRecordId);
    }
}
