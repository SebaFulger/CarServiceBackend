package com.carservice.erasure;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Closes a shop. Nothing is deleted yet: {@link ErasureJob} does that 30 days later. */
@Service
public class ShopClosingService {

    private final ShopRepository shops;
    private final UserRepository users;
    private final EmailQueue emails;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ShopClosingService(
            ShopRepository shops,
            UserRepository users,
            EmailQueue emails,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.shops = shops;
        this.users = users;
        this.emails = emails;
        this.auditLog = auditLog;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Every owner is told, also one who is deactivated: whoever closes a shop with a stolen password would deactivate the
     * others first.
     *
     * @param provenHash of the password that was just checked, outside of this transaction
     * @return when everything will be erased, or empty if the checked password is no longer the current one
     */
    @Transactional
    public Optional<Instant> close(SignedInUser me, String provenHash) {
        // Changes to the team wait for this lock, so nobody can lose the role meanwhile.
        Shop shop = shops.findAndLock(me.shopId()).filter(Shop::isActive).orElseThrow(ShopClosingService::noAccess);
        User user = users.findAndLock(me.userId()).filter(User::isActive).orElseThrow(ShopClosingService::noAccess);
        if (user.getRole() != Role.OWNER) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        if (!user.getPasswordHash().equals(provenHash)) {
            return Optional.empty();
        }
        shop.close(clock.instant());
        shops.saveAndFlush(shop);
        auditLog.record(me.userId(), AuditAction.CLOSED, AuditSubject.SHOP, shop.getId());
        users.findEmailsOfOwners().forEach(email -> emails.add(EmailKind.SHOP_CLOSED, email, shop.getId(), null));
        events.publishEvent(new ShopClosed());
        return shop.getErasedAfter();
    }

    /** What the next request would get, too. */
    private static ApiException noAccess() {
        return new ApiException(ErrorCode.UNAUTHENTICATED);
    }
}
