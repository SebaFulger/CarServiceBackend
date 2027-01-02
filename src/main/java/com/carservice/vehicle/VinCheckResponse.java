package com.carservice.vehicle;

import org.jspecify.annotations.Nullable;

/** @param vehicle the one in the shop that already has this VIN */
record VinCheckResponse(
        String vin, @Nullable String brand, @Nullable VehicleSummary vehicle) {}
