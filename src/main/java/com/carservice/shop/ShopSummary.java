package com.carservice.shop;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What every screen needs to know about the shop. */
public record ShopSummary(UUID id, String name, @Nullable String city, String currency, String timeZone) {

    public static ShopSummary from(Shop shop) {
        return new ShopSummary(
                shop.getId(),
                shop.getName(),
                shop.getCity(),
                shop.getCurrency(),
                shop.getTimeZone().getId());
    }
}
