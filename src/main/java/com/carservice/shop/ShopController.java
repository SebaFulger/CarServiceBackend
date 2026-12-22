package com.carservice.shop;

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

/** The shop is always the one of the session, so its id appears in no request. */
@RestController
@RequestMapping(path = "/api/v1/shop", produces = MediaType.APPLICATION_JSON_VALUE)
class ShopController {

    private final ShopService shops;

    ShopController(ShopService shops) {
        this.shops = shops;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    ShopResponse getShop(@AuthenticationPrincipal SignedInUser me) {
        return shops.get(me.shopId());
    }

    @RolesAllowed("OWNER")
    @PutMapping
    @Refuses(409)
    ShopResponse updateShop(@AuthenticationPrincipal SignedInUser me, @Valid @RequestBody UpdateShopRequest request) {
        return shops.update(me.shopId(), request);
    }
}
