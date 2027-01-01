package com.carservice.vehicle;

import java.util.UUID;

/** Published while the vehicle is locked, when its mileage was changed on its own page and not by a job. */
public record MileageTyped(UUID vehicleId) {}
