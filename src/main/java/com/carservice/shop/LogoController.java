package com.carservice.shop;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.web.SentFile;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class LogoController {

    private final LogoUploadService uploads;
    private final ShopService shops;

    LogoController(LogoUploadService uploads, ShopService shops) {
        this.uploads = uploads;
        this.shops = shops;
    }

    /** The body is the picture itself. Not under /shop, because only /uploads/ takes large bodies. */
    @RolesAllowed("OWNER")
    @PutMapping(
            path = "/uploads/logo",
            consumes = {MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE})
    @Refuses({409, 429, 503})
    ShopResponse uploadShopLogo(@AuthenticationPrincipal SignedInUser me, @RequestAttribute SentFile sentFile) {
        return uploads.upload(me, sentFile);
    }

    @RolesAllowed("OWNER")
    @DeleteMapping("/shop/logo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteShopLogo(@AuthenticationPrincipal SignedInUser me) {
        shops.changeLogo(me, null);
    }
}
