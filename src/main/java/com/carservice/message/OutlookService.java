package com.carservice.message;

import com.carservice.tenancy.SignedInUser;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Asks what all shops together have sent, and then, in a transaction of the shop, what its customers will hear. Not the other
 * way round, because a transaction keeps the shop it was opened for.
 */
@Service
class OutlookService {

    private final MessageQueue queue;
    private final AppointmentOutlooks appointments;
    private final MessageOutlooks messages;

    OutlookService(MessageQueue queue, AppointmentOutlooks appointments, MessageOutlooks messages) {
        this.queue = queue;
        this.appointments = appointments;
        this.messages = messages;
    }

    AppointmentOutlookResponse ofAppointment(SignedInUser me, UUID appointmentId) {
        return appointments.of(me, appointmentId, queue.smsRoom());
    }

    VehicleOutlookResponse ofVehicle(SignedInUser me, UUID vehicleId) {
        return messages.ofVehicle(me, vehicleId, queue.smsRoom());
    }

    CustomerReachResponse ofCustomer(SignedInUser me, UUID customerId) {
        return messages.ofCustomer(me, customerId);
    }
}
