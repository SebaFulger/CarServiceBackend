package com.carservice.message;

import com.carservice.appointment.SmsCount;
import com.carservice.appointment.SmsUsage;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Counts what may be billed. An SMS that nobody has answered for counts too, and one that was refused does not. */
@Component
class SmsOfMonth implements SmsCount {

    private final CustomerMessageRepository messages;
    private final ShopRepository shops;
    private final Channels channels;
    private final MessageProperties limits;
    private final Clock clock;

    SmsOfMonth(
            CustomerMessageRepository messages,
            ShopRepository shops,
            Channels channels,
            MessageProperties limits,
            Clock clock) {
        this.messages = messages;
        this.shops = shops;
        this.channels = channels;
        this.limits = limits;
        this.clock = clock;
    }

    @Override
    public SmsUsage usageOf(UUID shopId) {
        return usageAt(shops.findById(shopId).orElseThrow(), clock.instant());
    }

    /** @param at now, or later: then what is used by now, as far as it still counts */
    SmsUsage usageAt(Shop shop, Instant at) {
        ZoneId zone = shop.getTimeZone();
        boolean isNew = shop.isYoungerThan(MessageProperties.NEW_SHOP, at);
        Instant start = isNew
                // Before all that it has sent, also if a month has ended since.
                ? at.minus(MessageProperties.NEW_SHOP)
                : LocalDate.ofInstant(at, zone)
                        .withDayOfMonth(1)
                        .atStartOfDay(zone)
                        .toInstant();
        int used = Math.toIntExact(messages.countParts(start, start.minus(ReminderWindow.LONGEST_WAIT)));
        int limit = isNew ? Math.min(limits.smsPerNewShop(), limits.smsPerShop()) : limits.smsPerShop();
        return new SmsUsage(channels.haveSms(), used, limit, countedUntil(shop, at));
    }

    /** The day of the shop from which {@link #usageAt} counts anew. */
    LocalDate countedUntil(Shop shop, Instant at) {
        ZoneId zone = shop.getTimeZone();
        return shop.isYoungerThan(MessageProperties.NEW_SHOP, at)
                ? LocalDate.ofInstant(shop.getCreatedAt().plus(MessageProperties.NEW_SHOP), zone)
                : LocalDate.ofInstant(at, zone).withDayOfMonth(1).plusMonths(1);
    }
}
