package com.carservice.message;

import java.time.Instant;
import java.util.UUID;

/** A confirmed appointment that its customer may be reminded of. */
record ComingVisit(UUID appointmentId, UUID vehicleId, UUID customerId, Instant startsAt) {}
