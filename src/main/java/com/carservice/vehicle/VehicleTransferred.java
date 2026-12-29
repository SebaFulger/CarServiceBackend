package com.carservice.vehicle;

import com.carservice.tenancy.SignedInUser;
import java.util.UUID;

/** Published while the vehicle is locked. It belongs to someone else from now on. */
public record VehicleTransferred(SignedInUser by, UUID vehicleId) {}
