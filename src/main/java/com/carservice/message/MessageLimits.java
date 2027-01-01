package com.carservice.message;

import com.carservice.appointment.SmsUsage;
import com.carservice.shop.Shop;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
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

    /** Of this day. Keeps the sender that all shops share from looking like spam. Beyond it the shop should call. */
    Optional<MessageReason> findReached(Collection<String> addresses, Shop shop, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        Instant start = today.atStartOfDay(shop.getTimeZone()).toInstant();
        Instant planned = start.minus(ReminderWindow.LONGEST_WAIT);
        if (messages.countLeftTo(addresses, start, planned) >= limits.perCustomer()) {
            return Optional.of(MessageReason.CUSTOMER_LIMIT);
        }
        int most = shop.isYoungerThan(MessageProperties.NEW_SHOP, now) ? limits.perNewShop() : limits.perShop();
        return messages.countLeft(start, planned) >= most ? Optional.of(MessageReason.SHOP_LIMIT) : Optional.empty();
    }

    /**
     * All of its parts, or none. Of the shop itself, and of all shops together.
     *
     * @param at when it leaves, now or later: until then nobody knows what else is sent
     */
    boolean haveRoomFor(Sms sms, Shop shop, SmsRoom ofAll, Instant at) {
        return ofAll.fits(sms, at) && hasRoomInShop(sms, shop, at);
    }

    /**
     * For one that has no room. If only others have used it up, a reminder waits until there is some, which is the next morning
     * as a rule. Not one about an appointment, because somebody has to call now, and not for the next month of the shop.
     */
    Optional<Instant> waitsUntil(Sms sms, Shop shop, SmsRoom ofAll, MessageKind kind, Instant at) {
        return kind.isAboutAppointment() || !hasRoomInShop(sms, shop, at)
                ? Optional.empty()
                : Optional.of(hours.firstFrom(ofAll.moreAt(), shop.getTimeZone(), kind));
    }

    private boolean hasRoomInShop(Sms sms, Shop shop, Instant at) {
        SmsUsage usage = smsOfMonth.usageAt(shop, at);
        return usage.used() + sms.parts() <= usage.limit();
    }
}
