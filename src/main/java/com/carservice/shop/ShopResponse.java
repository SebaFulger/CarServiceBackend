package com.carservice.shop;

import com.carservice.common.Language;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record ShopResponse(
        UUID id,
        String name,
        @Nullable String taxId,
        @Nullable String phone,
        @Nullable String email,
        @Nullable String website,
        @Nullable String address,
        @Nullable String city,
        Currency currency,
        String timeZone,
        Language language,
        @Nullable BigDecimal labourRate,
        @Nullable String reportFooter,
        @Nullable String logoUrl,
        Instant updatedAt,
        int version) {

    /** @param logoUrl works for a few minutes, for anyone who has it */
    static ShopResponse from(Shop shop, @Nullable String logoUrl) {
        ShopDetails details = shop.details();
        return new ShopResponse(
                shop.getId(),
                details.name(),
                details.taxId(),
                details.phone(),
                details.email(),
                details.website(),
                details.address(),
                details.city(),
                details.currency(),
                shop.getTimeZone().getId(),
                details.language(),
                details.labourRate(),
                details.reportFooter(),
                logoUrl,
                shop.getUpdatedAt(),
                shop.getVersion());
    }
}
