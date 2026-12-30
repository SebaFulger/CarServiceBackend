package com.carservice.push;

import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/users/me/push-device", produces = MediaType.APPLICATION_JSON_VALUE)
class PushDeviceController {

    private final PushDevices devices;

    PushDeviceController(PushDevices devices) {
        this.devices = devices;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void registerPushDevice(@AuthenticationPrincipal SignedInUser me, @Valid @RequestBody PushDeviceRequest request) {
        devices.register(me, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forgetPushDevice(@AuthenticationPrincipal SignedInUser me) {
        devices.forgetPhoneOf(me.sessionId());
    }
}
