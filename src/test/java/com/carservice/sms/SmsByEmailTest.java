package com.carservice.sms;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Delivery;
import com.carservice.mail.Mailers;
import com.carservice.support.MailServer;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What a browser test finds in Mailpit. */
class SmsByEmailTest {

    @Test
    void arrivesAsAnEmailToTheNumber() {
        try (var server = new MailServer()) {
            Delivery answer = new SmsByEmail(Mailers.to(server.port()))
                    .send(UUID.randomUUID(), "+40744123456", "Auto Popescu: ... Stop: https://a.test/m#abc");

            assertThat(answer).isEqualTo(Delivery.ACCEPTED);
            assertThat(server.received()).singleElement().satisfies(mail -> {
                assertThat(mail.recipient()).isEqualTo("40744123456@sms.invalid");
                assertThat(mail.from()).isEqualTo("CarService <no-reply@carservice.test>");
                assertThat(mail.subject()).isEqualTo("SMS");
                assertThat(mail.text().strip()).isEqualTo("Auto Popescu: ... Stop: https://a.test/m#abc");
            });
        }
    }

    @Test
    void saysWhatTheMailServerSays() {
        try (var server = new MailServer()) {
            server.refuse("40744123456@sms.invalid", "450 4.2.0 greylisted");

            assertThat(new SmsByEmail(Mailers.to(server.port())).send(UUID.randomUUID(), "+40744123456", "Text"))
                    .isEqualTo(Delivery.REFUSED_FOR_NOW);
        }
    }
}
