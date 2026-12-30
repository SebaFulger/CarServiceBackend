package com.carservice.vehicle;

import java.util.UUID;

/** Published while the vehicle is locked. Its service records and files have to go with it. */
public record VehicleDeleted(UUID shopId, UUID vehicleId) {}
