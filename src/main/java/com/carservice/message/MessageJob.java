package com.carservice.message;

import com.carservice.common.Delivery;
import com.carservice.customer.ContactChannel;
import com.carservice.mail.Mailer;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.TenantScope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Plans what customers have to hear, and sends it. A message leaves once at most: it can get lost if the API stops while it
 * is on its way, and it cannot come twice (ADR 0023).
 */
@Component
class MessageJob {

    private static final Logger log = LoggerFactory.getLogger(MessageJob.class);

    /** A server that has not answered is left alone, because each further message would be lost to it as well. */
    private static final Duration PAUSE = Duration.ofMinutes(5);

    private final MessagePlanner planner;
    private final MessageQueue queue;
    private final MessageOutbox outbox;
    private final Mailer mailer;
    private final MessageNumbers numbers;
    private final ShopRepository shops;
    private final Clock clock;

    private Instant pausedUntil = Instant.EPOCH;

    MessageJob(
            MessagePlanner planner,
            MessageQueue queue,
            MessageOutbox outbox,
            Mailer mailer,
            MessageNumbers numbers,
            ShopRepository shops,
            Clock clock) {
        this.planner = planner;
        this.queue = queue;
        this.outbox = outbox;
        this.mailer = mailer;
        this.numbers = numbers;
        this.shops = shops;
        this.clock = clock;
    }

    /** Each shop in a transaction of its own, so that one that fails does not hold up the rest. */
    @Scheduled(cron = "${app.messages.plan-cron}")
    void plan() {
        for (UUID shop : shops.findActiveIds()) {
            try {
                TenantScope.inShop(shop, () -> planner.plan(shop));
            } catch (RuntimeException e) {
                log.error("Could not plan the messages of shop {}", shop, e);
            }
        }
    }

    /** One at a time: whatever is taken when the API stops stays without an answer. */
    @Scheduled(cron = "${app.messages.send-cron}")
    void sendDue() {
        for (DueMessage due : queue.findDue()) {
            if (clock.instant().isBefore(pausedUntil)) {
                return;
            }
            TenantScope.inShop(due.shopId(), () -> send(due));
        }
    }

    private void send(DueMessage due) {
        OutgoingMessage message;
        try {
            message = outbox.take(due.shopId(), due.id()).orElse(null);
        } catch (RuntimeException e) {
            log.error("Could not take message {}", due.id(), e);
            outbox.postpone(due.id());
            return;
        }
        if (message == null) {
            return;
        }
        Delivery answer = mailer.send(message.email());
        numbers.count(ContactChannel.EMAIL, answer);
        if (answer != Delivery.ACCEPTED) {
            log.warn("Message {} did not arrive for certain: {}", due.id(), answer);
        }
        if (answer == Delivery.NO_ANSWER) {
            pausedUntil = clock.instant().plus(PAUSE);
        }
        outbox.settle(message, answer);
    }
}
