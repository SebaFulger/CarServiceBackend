package com.carservice.message;

import com.carservice.appointment.MessageBarrier;
import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopBarriers;
import com.carservice.appointment.ShopSettings;
import com.carservice.customer.ContactChannel;
import com.carservice.shop.Shop;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** What keeps every message from a customer, whatever it says and whenever it would leave. */
@Component
class Barriers {

    private final ShopBarriers ofShops;

    Barriers(ShopBarriers ofShops) {
        this.ofShops = ofShops;
    }

    /** Whether the shop sends anything at all, whoever it is for. */
    boolean allowMessagesOf(Shop shop) {
        return shop.isActive() && ofShops.of(shop) == null;
    }

    /**
     * Whichever way it would go.
     *
     * @param chosen null if the shop has never chosen anything
     * @param reach null if there is nobody to write to
     * @param kind null for any of them
     * @return null if nothing does
     */
    @Nullable
    MessageBarrier find(Shop shop, @Nullable ShopSettings chosen, @Nullable Reach reach, @Nullable NoticeKind kind) {
        MessageBarrier ofShop = ofShops.of(shop);
        if (ofShop != null) {
            return ofShop;
        }
        if (reach == null) {
            return MessageBarrier.NO_CUSTOMER;
        }
        if (reach.archived()) {
            return MessageBarrier.ARCHIVED;
        }
        boolean switchedOn = chosen != null && (kind == null ? !chosen.notices().isEmpty() : chosen.tellsAbout(kind));
        return switchedOn ? null : MessageBarrier.SWITCHED_OFF;
    }

    /** The way that a message is expected to take, or why it takes none. Without the limits, which are about one message. */
    Way wayOf(Shop shop, @Nullable ShopSettings chosen, @Nullable Reach reach, @Nullable NoticeKind kind) {
        MessageBarrier barrier = find(shop, chosen, reach, kind);
        return barrier == null ? reach.choose(false, () -> true) : new Way(ContactChannel.EMAIL, barrier);
    }
}
