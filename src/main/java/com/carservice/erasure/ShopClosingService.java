package com.carservice.erasure;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.OwnersToTell;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Closes a shop. Nothing is deleted yet: {@link ErasureJob} does that 30 days later. */
@Service
public class ShopClosingService {

    private final ProvenCaller provenCaller;
    private final ShopRepository shops;
    private final OwnersToTell owners;
    private final EmailQueue emails;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ShopClosingService(
            ProvenCaller provenCaller,
            ShopRepository shops,
            OwnersToTell owners,
            EmailQueue emails,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.provenCaller = provenCaller;
        this.shops = shops;
        this.owners = owners;
        this.emails = emails;
        this.auditLog = auditLog;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @param provenHash of the password that was just checked, outside of this transaction
     * @return when everything will be erased, or empty if the checked password is no longer the current one
     */
    @Transactional
    public Optional<Instant> close(SignedInUser me, String provenHash) {
        return provenCaller.lockAsOwner(me, provenHash).flatMap(shop -> close(me, shop));
    }

    private Optional<Instant> close(SignedInUser me, Shop shop) {
        shop.close(clock.instant());
        shops.saveAndFlush(shop);
        auditLog.record(me.userId(), AuditAction.CLOSED, AuditSubject.SHOP, shop.getId());
        owners.findEmails().forEach(email -> emails.add(EmailKind.SHOP_CLOSED, email, shop.getId(), null));
        events.publishEvent(new ShopClosed());
        return shop.getErasedAfter();
    }
}
