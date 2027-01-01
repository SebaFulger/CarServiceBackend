package com.carservice.message;

import java.time.Instant;
import java.util.UUID;

/** When the customer of a vehicle heard last of some work on it. For the query. */
record WorkToldAt(UUID vehicleId, UUID jobTemplateId, Instant at) {}
