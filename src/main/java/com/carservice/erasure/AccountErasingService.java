package com.carservice.erasure;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.text.Texts;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import com.carservice.user.UserLostAccess;
import com.carservice.user.UserRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases the person behind an account and leaves the work, which belongs to the shop (ADR 0021). Whatever changes a team
 * locks the shop first, so of two owners who leave at the same moment the second one is the last.
 */
@Service
public class AccountErasingService {

    private static final Logger log = LoggerFactory.getLogger(AccountErasingService.class);

    private final ProvenCaller provenCaller;
    private final ShopRepository shops;
    private final UserRepository users;
    private final Erasures erasures;
    private final EmailQueue emails;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Texts<AccountText> texts = new Texts<>("accounts", AccountText.class);

    AccountErasingService(
            ProvenCaller provenCaller,
            ShopRepository shops,
            UserRepository users,
            Erasures erasures,
            EmailQueue emails,
            AuditLog auditLog,
            ApplicationEventPublisher events) {
        this.provenCaller = provenCaller;
        this.shops = shops;
        this.users = users;
        this.erasures = erasures;
        this.emails = emails;
        this.auditLog = auditLog;
        this.events = events;
    }

    /**
     * Tells the owners who stay, because whoever has a stolen password could do this too.
     *
     * @param provenHash of the password that was just checked, outside of this transaction
     * @return false if the checked password is no longer the current one
     */
    @Transactional
    public boolean eraseOwn(SignedInUser me, String provenHash) {
        return provenCaller
                .lock(me, provenHash)
                .map(caller -> {
                    // The role as it is now, under the lock, and not as it was when the request came in.
                    if (caller.user().getRole() == Role.OWNER && users.countActiveOwners() == 1) {
                        throw new ApiException(ErrorCode.LAST_OWNER);
                    }
                    emails.forgetPerson(me.userId(), caller.user().getEmail());
                    auditLog.record(me.userId(), AuditAction.ERASED, AuditSubject.USER, me.userId());
                    erase(caller.shop(), me.userId());
                    // Now without the one who has gone. Whose account it was is in no row of the queue either.
                    users.findEmailsOfActiveOwners()
                            .forEach(email -> emails.add(EmailKind.ACCOUNT_DELETED, email, me.shopId(), null));
                    return true;
                })
                .orElse(false);
    }

    /**
     * Without an email. After a restore, which may have brought back a time when this was the only owner. They are gone all the same, and
     * somebody has to look after the shop. The caller has opened its scope.
     *
     * @return false if somebody else was faster
     */
    @Transactional
    boolean eraseAgain(UUID shopId, UUID id) {
        Shop shop = shops.findAndLock(shopId).orElse(null);
        User returned = users.findIncludingFormer(id).orElse(null);
        if (shop == null || returned == null || returned.isErased()) {
            return false;
        }
        emails.forgetPerson(id, returned.getEmail());
        erase(shop, id);
        auditLog.recordBySystem(AuditAction.ERASED, AuditSubject.USER, id);
        if (shop.isActive() && users.countActiveOwners() == 0) {
            log.warn("Shop {} has no owner any more after a restore", shopId);
        }
        return true;
    }

    private void erase(Shop shop, UUID id) {
        // The sessions go anyway. This is for whatever else counts on them.
        events.publishEvent(new UserLostAccess(id));
        erasures.eraseUser(shop.getId(), id, texts.in(shop.getLanguage(), AccountText.DELETED_ACCOUNT));
    }
}
