package com.carservice.user;

import com.carservice.shop.Shop;
import com.carservice.shop.ShopSummary;
import com.carservice.tenancy.Role;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** @param termsToAccept the version of the terms that the shop has not accepted yet. Only for owners, or null */
public record CurrentUserResponse(
        UUID id,
        String fullName,
        String email,
        Role role,
        ShopSummary shop,
        int version,
        @Nullable LocalDate termsToAccept) {

    public static CurrentUserResponse from(User user, Shop shop, @Nullable LocalDate termsToAccept) {
        return new CurrentUserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                ShopSummary.from(shop),
                user.getVersion(),
                termsToAccept);
    }
}
