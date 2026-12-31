package com.carservice.vehicle;

import java.util.UUID;

/**
 * Published before a vehicle is locked to be deleted or given to somebody else, while nothing is locked yet. Whatever has
 * to lock people for that does it now, because they come before vehicles everywhere.
 */
public record VehicleLocking(UUID shopId, UUID vehicleId) {}
