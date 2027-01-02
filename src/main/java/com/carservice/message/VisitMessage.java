package com.carservice.message;

import java.time.Instant;
import java.util.UUID;

/**
 * A message about an appointment that its customer may have got, or will get.
 *
 * @param at when it left, or will
 */
record VisitMessage(UUID id, UUID appointmentId, Instant at) {}
