package com.carservice.feature;

import jakarta.annotation.security.PermitAll;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** What anyone may know about this server. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class PlatformController {

    private final DatabaseCheck database;
    private final FeatureSwitches switches;
    private final Uploads uploads;

    PlatformController(DatabaseCheck database, FeatureSwitches switches, Uploads uploads) {
        this.database = database;
        this.switches = switches;
        this.uploads = uploads;
    }

    /** For a monitor outside of the server, which can ask with HEAD as well. */
    @PermitAll
    @GetMapping("/health")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void getHealth() {
        database.requireAnswer();
    }

    @PermitAll
    @GetMapping("/features")
    FeaturesResponse getFeatures() {
        return new FeaturesResponse(switches.isOn(Feature.REGISTRATION), uploads.areOpen());
    }
}
