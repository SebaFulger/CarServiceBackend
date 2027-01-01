package com.carservice.message;

import com.carservice.appointment.MessageBarrier;
import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopSettings;
import com.carservice.customer.Customer;
import com.carservice.shop.Shop;
import org.jspecify.annotations.Nullable;

/** What keeps every message from a customer, whatever it says, whenever it would leave and whichever way it would go. */
final class Barriers {

    private Barriers() {}

    /**
     * @param chosen null if the shop has never chosen anything
     * @param customer null if there is nobody to write to
     * @param kind null for any of them
     * @return null if nothing does
     */
    static @Nullable MessageBarrier find(
            Shop shop, @Nullable ShopSettings chosen, @Nullable Customer customer, @Nullable NoticeKind kind) {
        MessageBarrier ofShop = MessageBarrier.of(shop);
        if (ofShop != null) {
            return ofShop;
        }
        if (customer == null) {
            return MessageBarrier.NO_CUSTOMER;
        }
        if (customer.isArchived()) {
            return MessageBarrier.ARCHIVED;
        }
        boolean switchedOn = chosen != null && (kind == null ? !chosen.notices().isEmpty() : chosen.tellsAbout(kind));
        return switchedOn ? null : MessageBarrier.SWITCHED_OFF;
    }
}
