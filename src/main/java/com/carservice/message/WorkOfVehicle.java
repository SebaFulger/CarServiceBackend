package com.carservice.message;

import java.util.UUID;

/** Maintenance of a type on a vehicle, whenever it was done last. */
record WorkOfVehicle(UUID vehicleId, UUID jobTemplateId) {}
