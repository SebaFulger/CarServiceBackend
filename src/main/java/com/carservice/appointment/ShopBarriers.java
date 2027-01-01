package com.carservice.appointment;

import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.shop.Shop;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** What keeps a shop from sending any message at all. */
@Component
public class ShopBarriers {

    private final FeatureSwitches switches;

    ShopBarriers(FeatureSwitches switches) {
        this.switches = switches;
    }

    /** @return the first that applies, or null */
    public @Nullable MessageBarrier of(Shop shop) {
        if (shop.areMessagesBlocked()) {
            return MessageBarrier.BLOCKED_BY_PLATFORM;
        }
        if (shop.hasPremiumNumber()) {
            return MessageBarrier.PREMIUM_NUMBER;
        }
        return switches.isOn(Feature.CUSTOMER_MESSAGES) ? null : MessageBarrier.PAUSED;
    }
}
