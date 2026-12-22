package com.carservice.shop;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record ShopResponse(
        UUID id,
        String name,
        @Nullable String taxId,
        @Nullable String phone,
        @Nullable String address,
        @Nullable String city,
        String currency,
        String timeZone,
        Instant updatedAt,
        int version) {

    static ShopResponse from(Shop shop) {
        return new ShopResponse(
                shop.getId(),
                shop.getName(),
                shop.getTaxId(),
                shop.getPhone(),
                shop.getAddress(),
                shop.getCity(),
                shop.getCurrency(),
                shop.getTimeZone().getId(),
                shop.getUpdatedAt(),
                shop.getVersion());
    }
}
