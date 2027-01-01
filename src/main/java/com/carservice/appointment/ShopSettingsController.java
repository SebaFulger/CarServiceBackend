package com.carservice.appointment;

import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/shop/settings", produces = MediaType.APPLICATION_JSON_VALUE)
class ShopSettingsController {

    private final ShopSettingsService settings;

    ShopSettingsController(ShopSettingsService settings) {
        this.settings = settings;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    ShopSettingsResponse getShopSettings(@AuthenticationPrincipal SignedInUser me) {
        return settings.get(me);
    }

    @RolesAllowed("OWNER")
    @PutMapping
    @Refuses(409)
    ShopSettingsResponse updateShopSettings(
            @AuthenticationPrincipal SignedInUser me, @Valid @RequestBody UpdateShopSettingsRequest request) {
        return settings.update(me, request);
    }
}
