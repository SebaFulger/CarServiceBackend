package com.carservice.maintenance;

import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/vehicles/{id}/maintenance", produces = MediaType.APPLICATION_JSON_VALUE)
class MaintenanceController {

    private final MaintenanceService maintenance;

    MaintenanceController(MaintenanceService maintenance) {
        this.maintenance = maintenance;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    @Refuses(404)
    MaintenancePlanResponse listMaintenance(@PathVariable UUID id) {
        return maintenance.list(id);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PutMapping("/{jobTemplateId}")
    @Refuses({404, 409})
    MaintenanceResponse setMaintenance(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @PathVariable UUID jobTemplateId,
            @Valid @RequestBody SetMaintenanceRequest request) {
        return maintenance.set(me, id, jobTemplateId, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @DeleteMapping("/{jobTemplateId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void deleteMaintenance(
            @AuthenticationPrincipal SignedInUser me, @PathVariable UUID id, @PathVariable UUID jobTemplateId) {
        maintenance.delete(me, id, jobTemplateId);
    }
}
