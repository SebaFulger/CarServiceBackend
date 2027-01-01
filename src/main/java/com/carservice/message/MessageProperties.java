package com.carservice.message;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param from the sender, whose name is replaced by that of the shop. Empty for the one of all other emails
 * @param fromHour and toHour when messages may leave, on the clock of the shop. 0 and 24 mean at any time
 * @param perCustomer how many an address gets from a shop in a day, whichever customers have it
 * @param perShop how many a shop sends in a day
 * @param perNewShop the same in its first 14 days
 * @param callsPerDay how many calls a shop can note in 24 hours
 * @param smsPerShop how many parts of SMS a shop sends in a month
 * @param smsPerNewShop the same for its first 14 days together
 * @param smsPerDay the same for all shops together in 24 hours
 */
@Validated
@ConfigurationProperties("app.messages")
record MessageProperties(
        String from,
        @Min(0) @Max(23) int fromHour,
        @Min(1) @Max(24) int toHour,
        @Positive int perCustomer,
        @Positive int perShop,
        @Positive int perNewShop,
        @Positive int callsPerDay,
        @PositiveOrZero int smsPerShop,
        @PositiveOrZero int smsPerNewShop,
        @PositiveOrZero int smsPerDay) {

    /** How long a shop is new. Registering is free, so until then it cannot do much harm to the sender of all. */
    static final Duration NEW_SHOP = Duration.ofDays(14);

    /** Reminders of a day leave between 10:00 and the end. */
    @AssertTrue(message = "APP_MESSAGES_TOHOUR has to be after APP_MESSAGES_FROMHOUR, and after 10")
    boolean isLeavingTimeForReminders() {
        return toHour > Math.max(fromHour, SendingHours.REMINDERS_FROM);
    }

    @AssertTrue(message = "APP_MESSAGES_FROM is not an address, see README.md")
    boolean isFromAnAddress() {
        if (from.isBlank()) {
            return true;
        }
        try {
            new InternetAddress(from, true);
            return true;
        } catch (AddressException e) {
            return false;
        }
    }
}
