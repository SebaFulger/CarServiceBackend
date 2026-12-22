package com.carservice.vehicle;

import java.util.UUID;

/** Published while the vehicle is locked. Its service records have to go with it. */
public record VehicleDeleted(UUID vehicleId) {}
