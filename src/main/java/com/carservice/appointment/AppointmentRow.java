package com.carservice.appointment;

import com.carservice.customer.Customer;
import com.carservice.user.User;
import com.carservice.vehicle.Vehicle;
import org.jspecify.annotations.Nullable;

/** An appointment with all that it names, from one query. */
record AppointmentRow(
        Appointment appointment,
        @Nullable Vehicle vehicle,
        @Nullable Customer customer,
        @Nullable User mechanic) {}
