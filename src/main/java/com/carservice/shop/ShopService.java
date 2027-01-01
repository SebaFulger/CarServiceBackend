package com.carservice.shop;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.storage.DiscardedFile;
import com.carservice.storage.FileStorage;
import com.carservice.storage.StoredFile;
import com.carservice.tenancy.SignedInUser;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ShopService {

    /** For the log, which keeps only that it changed. */
    private record Logo(@Nullable String logo) {}

    private final ShopRepository shops;
    private final FileStorage files;
    private final LogoProperties settings;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;

    ShopService(
            ShopRepository shops,
            FileStorage files,
            LogoProperties settings,
            AuditLog auditLog,
            ApplicationEventPublisher events) {
        this.shops = shops;
        this.files = files;
        this.settings = settings;
        this.auditLog = auditLog;
        this.events = events;
    }

    @Transactional(readOnly = true)
    ShopResponse get(UUID shopId) {
        return withLogo(shops.findById(shopId).orElseThrow());
    }

    @Transactional
    ShopResponse update(SignedInUser me, UpdateShopRequest request) {
        Shop shop = shops.findAndLock(me.shopId()).orElseThrow();
        shop.requireVersion(request.version());
        ShopDetails before = shop.details();
        if (shop.getCurrency() != request.currency()) {
            events.publishEvent(new ShopCurrencyChanging(shop.getId()));
        }
        shop.updateDetails(request.details());
        shops.saveAndFlush(shop);
        auditLog.recordChange(
                me.userId(), AuditAction.UPDATED, AuditSubject.SHOP, shop.getId(), before, shop.details());
        return withLogo(shop);
    }

    /**
     * Whichever logo the shop had before is deleted.
     *
     * @param logo null for none
     */
    @Transactional
    ShopResponse changeLogo(SignedInUser me, @Nullable StoredFile logo) {
        Shop shop = shops.findAndLock(me.shopId()).orElseThrow();
        Logo before = new Logo(shop.getLogoKey());
        Logo after = new Logo(logo == null ? null : logo.key());
        shop.changeLogo(after.logo());
        shops.saveAndFlush(shop);
        if (logo != null) {
            files.keep(logo);
        }
        if (before.logo() != null) {
            files.deleteLater(List.of(discarded(before.logo(), shop)));
        }
        auditLog.recordChange(me.userId(), AuditAction.UPDATED, AuditSubject.SHOP, shop.getId(), before, after);
        return withLogo(shop);
    }

    /** The size of a logo is stored nowhere, so it counts as the largest there can be. */
    private DiscardedFile discarded(String logo, Shop shop) {
        return new DiscardedFile(
                logo, shop.getId(), null, Math.toIntExact(settings.maxSize().toBytes()));
    }

    /** Without a storage a shop simply has no logo to show. */
    private ShopResponse withLogo(Shop shop) {
        String address =
                Optional.ofNullable(shop.getLogoKey()).flatMap(files::addressOf).orElse(null);
        return ShopResponse.from(shop, address);
    }
}
