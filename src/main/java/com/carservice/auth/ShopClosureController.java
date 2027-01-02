package com.carservice.auth;

import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/shop/closure", produces = MediaType.APPLICATION_JSON_VALUE)
class ShopClosureController {

    private final ShopClosureService closures;

    ShopClosureController(ShopClosureService closures) {
        this.closures = closures;
    }

    @RolesAllowed("OWNER")
    @PostMapping
    @Refuses(429)
    ShopClosureResponse closeShop(
            @AuthenticationPrincipal SignedInUser me, @Valid @RequestBody CloseShopRequest request) {
        return closures.close(me, request);
    }
}
