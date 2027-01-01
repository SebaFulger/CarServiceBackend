package com.carservice.user;

import com.carservice.shop.Shop;
import com.carservice.shop.ShopSummary;
import com.carservice.tenancy.Role;
import java.util.UUID;

public record CurrentUserResponse(UUID id, String fullName, String email, Role role, ShopSummary shop, int version) {

    public static CurrentUserResponse from(User user, Shop shop) {
        return new CurrentUserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                ShopSummary.from(shop),
                user.getVersion());
    }
}
