package com.carservice.sms;

import com.carservice.common.Delivery;
import com.carservice.mail.CustomerEmail;
import com.carservice.mail.Mailer;
import java.util.UUID;

/** Stands in for a provider on a developer's machine: the text arrives where all emails do, such as in Mailpit. */
class SmsByEmail implements SmsGateway {

    private final Mailer mailer;

    SmsByEmail(Mailer mailer) {
        this.mailer = mailer;
    }

    @Override
    public Delivery send(UUID id, String number, String text) {
        return mailer.send(new CustomerEmail(number.substring(1) + "@sms.invalid", "", null, null, "SMS", text));
    }
}
