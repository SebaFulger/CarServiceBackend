package com.carservice.message;

import com.carservice.appointment.SmsCount;
import com.carservice.appointment.SmsUsage;
import com.carservice.shop.Shop;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** How much a shop may still send. Whoever sends holds the lock on the settings, or two at once would each be the last one. */
@Component
class MessageLimits {

    private static final Duration NEW_SHOP = Duration.ofDays(14);

    private final CustomerMessageRepository messages;
    private final SmsCount smsCount;
    private final MessageProperties limits;

    MessageLimits(CustomerMessageRepository messages, SmsCount smsCount, MessageProperties limits) {
        this.messages = messages;
        this.smsCount = smsCount;
        this.limits = limits;
    }

    /** Of this day. Keeps the sender that all shops share from looking like spam. Beyond it the shop should call. */
    Optional<MessageReason> findReached(Collection<String> addresses, Shop shop, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        Instant start = today.atStartOfDay(shop.getTimeZone()).toInstant();
        Instant planned = start.minus(ReminderWindow.LONGEST_WAIT);
        if (messages.countLeftTo(addresses, start, planned) >= limits.perCustomer()) {
            return Optional.of(MessageReason.CUSTOMER_LIMIT);
        }
        int most = shop.isYoungerThan(NEW_SHOP, now) ? limits.perNewShop() : limits.perShop();
        return messages.countLeft(start, planned) >= most ? Optional.of(MessageReason.SHOP_LIMIT) : Optional.empty();
    }

    /** In this month. All of its parts, or none. */
    boolean haveRoomFor(Sms sms, Shop shop) {
        SmsUsage usage = smsCount.usageOf(shop.getId());
        return usage.used() + sms.parts() <= usage.limit();
    }
}
