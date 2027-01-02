package com.carservice.message;

import com.carservice.appointment.SmsUsage;
import com.carservice.shop.Shop;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * What a shop may still send, as things are at one moment. Reads each number once, however often it is asked: a vehicle can
 * need many things.
 */
final class RoomLeft {

    private final CustomerMessageRepository messages;
    private final SmsOfMonth smsOfMonth;
    private final SendingHours hours;
    private final MessageProperties limits;
    private final Shop shop;
    private final SmsRoom ofAll;
    private final Instant now;

    private final Map<Collection<String>, Optional<MessageReason>> reachedToday = new HashMap<>();

    /** By the day until which the numbers count. */
    private final Map<LocalDate, SmsUsage> smsUsed = new HashMap<>();

    /** @param ofAll what all shops together may still send by SMS */
    RoomLeft(
            CustomerMessageRepository messages,
            SmsOfMonth smsOfMonth,
            SendingHours hours,
            MessageProperties limits,
            Shop shop,
            SmsRoom ofAll,
            Instant now) {
        this.messages = messages;
        this.smsOfMonth = smsOfMonth;
        this.hours = hours;
        this.limits = limits;
        this.shop = shop;
        this.ofAll = ofAll;
        this.now = now;
    }

    /**
     * Whether too much has left today, to somebody with these addresses or from the whole shop. Keeps the sender that all shops
     * share from looking like spam. Beyond it the shop should call.
     *
     * @param leaves when the next message does. What is sent until another day nobody knows, so then it is empty
     */
    Optional<MessageReason> findReached(Collection<String> addresses, Instant leaves) {
        return dayOf(leaves).equals(dayOf(now))
                ? reachedToday.computeIfAbsent(addresses, this::countToday)
                : Optional.empty();
    }

    private Optional<MessageReason> countToday(Collection<String> addresses) {
        Instant start = dayOf(now).atStartOfDay(shop.getTimeZone()).toInstant();
        Instant planned = start.minus(ReminderWindow.LONGEST_WAIT);
        if (messages.countLeftTo(addresses, start, planned) >= limits.perCustomer()) {
            return Optional.of(MessageReason.CUSTOMER_LIMIT);
        }
        int most = shop.isYoungerThan(MessageProperties.NEW_SHOP, now) ? limits.perNewShop() : limits.perShop();
        return messages.countLeft(start, planned) >= most ? Optional.of(MessageReason.SHOP_LIMIT) : Optional.empty();
    }

    /** When a reminder leaves that the shop has no room for today. */
    Instant tomorrow(MessageKind kind) {
        ZoneId zone = shop.getTimeZone();
        return hours.firstFrom(dayOf(now).plusDays(1).atStartOfDay(zone).toInstant(), zone, kind);
    }

    /**
     * All of its parts, or none. Of the shop itself, and of all shops together.
     *
     * @param leaves now or later: until then nobody knows what else is sent
     */
    boolean fits(Sms sms, Instant leaves) {
        return ofAll.fits(sms, leaves) && fitsInShop(sms, leaves);
    }

    /**
     * For one that has no room. If only others have used it up, a reminder waits until there is some, which is the next morning
     * as a rule. Not one about an appointment, because somebody has to call now, and not for the next month of the shop.
     */
    Optional<Instant> waitsUntil(Sms sms, MessageKind kind, Instant leaves) {
        return kind.isAboutAppointment() || !fitsInShop(sms, leaves)
                ? Optional.empty()
                : Optional.of(hours.firstFrom(ofAll.moreAt(), shop.getTimeZone(), kind));
    }

    private boolean fitsInShop(Sms sms, Instant leaves) {
        SmsUsage usage = smsUsed.computeIfAbsent(
                smsOfMonth.countedUntil(shop, leaves), until -> smsOfMonth.usageAt(shop, leaves));
        return usage.used() + sms.parts() <= usage.limit();
    }

    private LocalDate dayOf(Instant moment) {
        return LocalDate.ofInstant(moment, shop.getTimeZone());
    }
}
