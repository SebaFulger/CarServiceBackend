package com.carservice.message;

import java.time.Instant;

/**
 * What all shops together may still send by SMS, in any 24 hours.
 *
 * @param parts that may leave now
 * @param moreAt when there is room again for an SMS of two parts, if there is none now
 */
record SmsRoom(int parts, Instant moreAt) {

    boolean fits(Sms sms, Instant at) {
        return sms.parts() <= parts || !at.isBefore(moreAt);
    }
}
