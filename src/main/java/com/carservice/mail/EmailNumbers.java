package com.carservice.mail;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/** What the alerts look at: whether the emails about accounts leave. Nothing here names a shop or a person. */
@Component
class EmailNumbers {

    EmailNumbers(EmailQueue queue, MeterRegistry metrics) {
        register(
                "waiting",
                "How long the oldest email about an account waits that has not left, without those whose address was refused",
                EmailQueue::oldestWaiting,
                queue,
                metrics);
        register(
                "refused",
                "How long the oldest one waits whose address was refused, if the mail server has taken none since",
                EmailQueue::oldestRefused,
                queue,
                metrics);
    }

    private static void register(
            String name,
            String description,
            Function<EmailQueue, Duration> age,
            EmailQueue queue,
            MeterRegistry metrics) {
        Gauge.builder(
                        "carservice.emails." + name,
                        queue,
                        emails -> age.apply(emails).toSeconds())
                .description(description)
                .baseUnit("seconds")
                .register(metrics);
    }
}
