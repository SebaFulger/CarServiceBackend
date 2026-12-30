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
 * Looks once more, right before something that cannot be taken back, whether the caller still has their access and the
 * password that was checked outside of the transaction.
 */
@Component
class ProvenCaller {

    record Locked(Shop shop, User user) {}

    private final ShopRepository shops;
    private final UserRepository users;

    ProvenCaller(ShopRepository shops, UserRepository users) {
        this.shops = shops;
        this.users = users;
    }

    /**
     * Changes to the team wait for the lock on the shop, so nobody can lose the role until this transaction is over.
     *
     * @return empty if the checked password is no longer the current one
     */
    Optional<Locked> lock(SignedInUser me, String provenHash) {
        Shop shop = shops.findAndLock(me.shopId()).filter(Shop::isActive).orElseThrow(ProvenCaller::noAccess);
        User user = users.findAndLock(me.userId()).filter(User::isActive).orElseThrow(ProvenCaller::noAccess);
        return Optional.of(new Locked(shop, user))
                .filter(locked -> user.getPasswordHash().equals(provenHash));
    }

    /** The same for what only an owner may do. */
    Optional<Shop> lockAsOwner(SignedInUser me, String provenHash) {
        Optional<Locked> caller = lock(me, provenHash);
        if (caller.isPresent() && caller.get().user().getRole() != Role.OWNER) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        return caller.map(Locked::shop);
    }

    /** What the next request would get, too. */
    private static ApiException noAccess() {
        return new ApiException(ErrorCode.UNAUTHENTICATED);
    }
}
