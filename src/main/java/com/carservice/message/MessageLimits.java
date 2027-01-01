package com.carservice.message;

import com.carservice.shop.Shop;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** How much a shop may still send. Whoever sends holds the lock on the settings, or two at once would each be the last one. */
@Component
class MessageLimits {

    private final CustomerMessageRepository messages;
    private final SmsOfMonth smsOfMonth;
    private final SendingHours hours;
    private final MessageProperties limits;

    MessageLimits(
            CustomerMessageRepository messages, SmsOfMonth smsOfMonth, SendingHours hours, MessageProperties limits) {
        this.messages = messages;
        this.smsOfMonth = smsOfMonth;
        this.hours = hours;
        this.limits = limits;
    }

    /** What is left at this moment. Once something has been sent, ask again. */
    RoomLeft roomOf(Shop shop, SmsRoom ofAll, Instant now) {
        return new RoomLeft(messages, smsOfMonth, hours, limits, shop, ofAll, now);
    }
}
