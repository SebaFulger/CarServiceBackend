package com.carservice.appointment;

/** How far an appointment is. Any may follow any other. The database keeps a mechanic busy with two of them. */
public enum AppointmentStatus {
    REQUESTED,
    CONFIRMED,
    IN_SHOP,
    DONE,
    CANCELLED,
    NO_SHOW
}
