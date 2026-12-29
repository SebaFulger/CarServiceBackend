package com.carservice.shop;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.tenancy.SignedInUser;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ShopService {

    private final ShopRepository shops;
    private final AuditLog auditLog;

    ShopService(ShopRepository shops, AuditLog auditLog) {
        this.shops = shops;
        this.auditLog = auditLog;
    }

    @Transactional(readOnly = true)
    ShopResponse get(UUID shopId) {
        return ShopResponse.from(find(shopId));
    }

    @Transactional
    ShopResponse update(SignedInUser me, UpdateShopRequest request) {
        Shop shop = find(me.shopId());
        shop.requireVersion(request.version());
        ShopDetails before = shop.details();
        shop.updateDetails(request.details());
        shops.saveAndFlush(shop);
        auditLog.recordChange(
                me.userId(), AuditAction.UPDATED, AuditSubject.SHOP, shop.getId(), before, shop.details());
        return ShopResponse.from(shop);
    }

    private Shop find(UUID shopId) {
        return shops.findById(shopId).orElseThrow();
    }
}
