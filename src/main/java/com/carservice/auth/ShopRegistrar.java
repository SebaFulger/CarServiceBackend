package com.carservice.auth;

import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Creates a shop and its first owner, both or neither. */
@Component
class ShopRegistrar {

    private final ShopRepository shops;
    private final UserRepository users;

    ShopRegistrar(ShopRepository shops, UserRepository users) {
        this.shops = shops;
        this.users = users;
    }

    @Transactional
    RegistrationResponse create(UUID shopId, RegisterRequest request, String passwordHash) {
        shops.save(new Shop(shopId, request.shopName()));
        User owner = users.save(new User(request.email(), request.fullName(), passwordHash, Role.OWNER));
        return new RegistrationResponse(shopId, owner.getId());
    }
}
