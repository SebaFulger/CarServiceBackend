package com.carservice.mail;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** What the alerts look at: whether the emails about accounts leave. Nothing here names a shop or a person. */
@Component
class EmailNumbers {

    EmailNumbers(EmailQueue queue, MeterRegistry metrics) {
        Gauge.builder(
                        "carservice.emails.waiting",
                        queue,
                        emails -> emails.oldestWaiting().toSeconds())
                .description("How long the oldest email about an account waits that has not left")
                .baseUnit("seconds")
                .register(metrics);
    }
}
