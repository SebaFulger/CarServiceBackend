package com.carservice.shop;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ShopService {

    private final ShopRepository shops;

    ShopService(ShopRepository shops) {
        this.shops = shops;
    }

    @Transactional(readOnly = true)
    ShopResponse get(UUID shopId) {
        return ShopResponse.from(find(shopId));
    }

    @Transactional
    ShopResponse update(UUID shopId, UpdateShopRequest request) {
        Shop shop = find(shopId);
        shop.requireVersion(request.version());
        shop.updateDetails(request.name(), request.taxId(), request.phone(), request.address(), request.city());
        return ShopResponse.from(shops.saveAndFlush(shop));
    }

    private Shop find(UUID shopId) {
        return shops.findById(shopId).orElseThrow();
    }
}
