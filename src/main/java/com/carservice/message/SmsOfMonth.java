package com.carservice.message;

import com.carservice.appointment.SmsCount;
import com.carservice.appointment.SmsUsage;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.Clock;
import java.time.Instant;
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
        Shop shop = shops.findById(shopId).orElseThrow();
        Instant start = shop.today(clock)
                .withDayOfMonth(1)
                .atStartOfDay(shop.getTimeZone())
                .toInstant();
        int used = Math.toIntExact(messages.countParts(start, start.minus(ReminderWindow.LONGEST_WAIT)));
        return new SmsUsage(channels.haveSms(), used, limits.smsPerShop());
    }
}
