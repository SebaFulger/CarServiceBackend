package com.carservice.admin;

import com.carservice.feature.Feature;
import com.carservice.feature.FeatureStateResponse;
import com.carservice.feature.FeatureSwitches;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Switches a feature off for everybody, and on again (ADR 0030). */
@RestController
@RequestMapping(path = "/api/v1/admin/features", produces = MediaType.APPLICATION_JSON_VALUE)
class AdminFeatureController {

    private final FeatureSwitches switches;

    AdminFeatureController(FeatureSwitches switches) {
        this.switches = switches;
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @GetMapping
    List<FeatureStateResponse> listFeatures() {
        return switches.list();
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @PutMapping("/{feature}")
    FeatureStateResponse switchFeature(
            @AuthenticationPrincipal PlatformAdmin me,
            @PathVariable Feature feature,
            @Valid @RequestBody SwitchFeatureRequest request) {
        return switches.change(feature, request.enabled(), request.reason(), me.id());
    }
}
