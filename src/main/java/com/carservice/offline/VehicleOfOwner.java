package com.carservice.offline;

import com.carservice.customer.Customer;
import com.carservice.vehicle.Vehicle;
import org.jspecify.annotations.Nullable;

/** A row, with everything that the answer shows of a vehicle. */
record VehicleOfOwner(Vehicle vehicle, @Nullable Customer owner) {}
