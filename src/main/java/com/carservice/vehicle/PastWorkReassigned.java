package com.carservice.vehicle;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Published while the vehicle is locked. Its work that names one customer has to name the other.
 *
 * @param from null for work that names nobody
 * @param to null if it is to name nobody
 */
public record PastWorkReassigned(
        UUID vehicleId, @Nullable UUID from, @Nullable UUID to) {}
