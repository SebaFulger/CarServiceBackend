package com.carservice.message;

import com.carservice.common.Delivery;
import com.carservice.customer.ContactChannel;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.springframework.stereotype.Component;

/** What the alerts look at: whether messages leave, and what becomes of them. Nothing here names a shop or a customer. */
@Component
class MessageNumbers {

    private static final String ANSWERS = "carservice.messages";

    private final MeterRegistry metrics;

    /** All are there from the start, because Prometheus does not see the first of a series as a change. */
    MessageNumbers(MessageQueue queue, MeterRegistry metrics) {
        this.metrics = metrics;
        Gauge.builder(
                        ANSWERS + ".waiting",
                        queue,
                        waiting -> waiting.oldestCouldHaveLeft().toSeconds())
                .description("How long the oldest message that may leave now could have left already")
                .baseUnit("seconds")
                .register(metrics);
        Gauge.builder(ANSWERS + ".sms.day", queue, MessageQueue::smsShareOfDay)
                .description("How much of the SMS that all shops together may send in 24 hours is used")
                .baseUnit("ratio")
                .register(metrics);
        for (ContactChannel channel : List.of(ContactChannel.EMAIL, ContactChannel.SMS)) {
            for (Delivery answer : Delivery.values()) {
                counter(channel, answer);
            }
        }
    }

    void count(ContactChannel channel, Delivery answer) {
        counter(channel, answer).increment();
    }

    private Counter counter(ContactChannel channel, Delivery answer) {
        String outcome = switch (answer) {
            case ACCEPTED -> "accepted";
            case REFUSED_FOR_GOOD, REFUSED_FOR_NOW -> "refused";
            case NO_ANSWER -> "unknown";
        };
        return Counter.builder(ANSWERS)
                .description("Messages to customers, by what the provider has said")
                .tag("channel", channel.name())
                .tag("outcome", outcome)
                .register(metrics);
    }
}
