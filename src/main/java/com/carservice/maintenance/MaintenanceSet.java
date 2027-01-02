package com.carservice.maintenance;

import java.util.UUID;

/** Published while the vehicle is locked, when somebody has changed what it needs. The jobs know how far it goes. */
public record MaintenanceSet(UUID vehicleId, UUID jobTemplateId) {}
