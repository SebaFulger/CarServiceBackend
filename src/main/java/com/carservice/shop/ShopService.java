package com.carservice.shop;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.tenancy.SignedInUser;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ShopService {

    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;

    ShopService(ShopRepository shops, AuditLog auditLog, ApplicationEventPublisher events) {
        this.shops = shops;
        this.auditLog = auditLog;
        this.events = events;
    }

    @Transactional(readOnly = true)
    ShopResponse get(UUID shopId) {
        return ShopResponse.from(shops.findById(shopId).orElseThrow());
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
        return ShopResponse.from(shop);
    }
}
