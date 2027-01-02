package com.carservice.storage;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What is kept of a file until it goes: enough to count it for its shop, and for an erasure to find it. Random ids and a
 * number, nothing about a person.
 *
 * @param vehicleId null if it was not about a vehicle
 */
public record DiscardedFile(
        String key, UUID shopId, @Nullable UUID vehicleId, int sizeBytes) {}
