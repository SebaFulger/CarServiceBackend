package com.carservice.vehicle;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record VinCheckRequest(@NotBlank @Size(max = 25) @ValidVin String vin) {}
