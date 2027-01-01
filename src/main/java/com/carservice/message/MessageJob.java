package com.carservice.message;

import com.carservice.common.Delivery;
import com.carservice.customer.ContactChannel;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.mail.Mailer;
import com.carservice.shop.ShopRepository;
import com.carservice.sms.SmsGateway;
import com.carservice.tenancy.TenantScope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
    private final Optional<SmsGateway> sms;
    private final MessageNumbers numbers;
    private final ShopRepository shops;
    private final FeatureSwitches switches;
    private final Clock clock;

    /** Each on its own: a provider of SMS that hangs says nothing about the mail server. */
    private final Map<ContactChannel, Instant> pausedUntil = new ConcurrentHashMap<>();

    MessageJob(
            MessagePlanner planner,
            MessageQueue queue,
            MessageOutbox outbox,
            Mailer mailer,
            Optional<SmsGateway> sms,
            MessageNumbers numbers,
            ShopRepository shops,
            FeatureSwitches switches,
            Clock clock) {
        this.planner = planner;
        this.queue = queue;
        this.outbox = outbox;
        this.mailer = mailer;
        this.sms = sms;
        this.numbers = numbers;
        this.shops = shops;
        this.switches = switches;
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

    /** One at a time: whatever is taken when the API stops stays without an answer. One that fails does not hold up the rest. */
    @Scheduled(cron = "${app.messages.send-cron}")
    void sendDue() {
        if (!switches.isOn(Feature.CUSTOMER_MESSAGES)) {
            return;
        }
        List<DueMessage> all = queue.findDue();
        if (all.isEmpty()) {
            return;
        }
        SmsRoom room = queue.smsRoom();
        for (DueMessage due : all) {
            var run = new SendingRun(pausedUntil, room);
            boolean smsMayHaveLeft;
            try {
                smsMayHaveLeft = TenantScope.inShop(due.shopId(), () -> send(due, run));
            } catch (RuntimeException e) {
                log.error("Could not note what became of message {}", due.id(), e);
                smsMayHaveLeft = true;
            }
            if (smsMayHaveLeft) {
                room = queue.smsRoom();
            }
        }
    }

    /** @return whether an SMS may have left, and with it some of the room for the others */
    private boolean send(DueMessage due, SendingRun run) {
        OutgoingMessage message;
        try {
            message = outbox.take(due.shopId(), due.id(), run).orElse(null);
        } catch (RuntimeException e) {
            log.error("Could not take message {}", due.id(), e);
            outbox.postpone(due.id());
            return false;
        }
        if (message == null) {
            return false;
        }
        Delivery answer = handOver(message);
        numbers.count(message.channel(), answer);
        if (answer != Delivery.ACCEPTED) {
            log.warn("Message {} did not arrive for certain: {}", due.id(), answer);
        }
        if (answer == Delivery.NO_ANSWER) {
            pausedUntil.put(message.channel(), clock.instant().plus(PAUSE));
        }
        outbox.settle(message, answer);
        return message.sms() != null && answer.mayHaveLeft();
    }

    private Delivery handOver(OutgoingMessage message) {
        return message.sms() == null
                ? mailer.send(message.email())
                : sms.orElseThrow()
                        .send(
                                message.id(),
                                message.sms().number(),
                                message.sms().text());
    }
}
