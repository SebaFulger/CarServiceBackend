package com.carservice.vehicle;

import com.carservice.tenancy.SignedInUser;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Published while the vehicle is locked. Its work that names one customer has to name the other. Whoever owns the work may
 * refuse, and then nothing changes.
 *
 * @param by who wants it
 * @param from null for work that names nobody
 * @param to null if it is to name nobody
 */
public record PastWorkReassigned(
        SignedInUser by,
        UUID vehicleId,
        @Nullable UUID from,
        @Nullable UUID to) {}
