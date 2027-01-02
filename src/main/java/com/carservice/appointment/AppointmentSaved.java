package com.carservice.appointment;

import java.util.UUID;

/** Published after an appointment was made or changed, while it is locked. Its customer may have to hear of it. */
public record AppointmentSaved(UUID shopId, UUID appointmentId) {}
