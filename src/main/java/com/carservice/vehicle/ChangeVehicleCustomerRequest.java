package com.carservice.vehicle;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

record ChangeVehicleCustomerRequest(
        UUID customerId,
        @NotNull CustomerChangeMode mode,
        @NotNull Integer version) {}
