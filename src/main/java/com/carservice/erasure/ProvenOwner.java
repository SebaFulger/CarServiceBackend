package com.carservice.erasure;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Looks once more, right before something that cannot be taken back, whether the caller is still an owner and still has
 * the password that was checked outside of the transaction.
 */
@Component
class ProvenOwner {

    private final ShopRepository shops;
    private final UserRepository users;

    ProvenOwner(ShopRepository shops, UserRepository users) {
        this.shops = shops;
        this.users = users;
    }

    /**
     * Changes to the team wait for the lock on the shop, so nobody can lose the role until this transaction is over.
     *
     * @return the shop, or empty if the checked password is no longer the current one
     */
    Optional<Shop> lockShop(SignedInUser me, String provenHash) {
        Shop shop = shops.findAndLock(me.shopId()).filter(Shop::isActive).orElseThrow(ProvenOwner::noAccess);
        User user = users.findAndLock(me.userId()).filter(User::isActive).orElseThrow(ProvenOwner::noAccess);
        if (user.getRole() != Role.OWNER) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        return Optional.of(shop).filter(locked -> user.getPasswordHash().equals(provenHash));
    }

    /** What the next request would get, too. */
    private static ApiException noAccess() {
        return new ApiException(ErrorCode.UNAUTHENTICATED);
    }
}
