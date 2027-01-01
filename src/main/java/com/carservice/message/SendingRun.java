package com.carservice.message;

import com.carservice.customer.ContactChannel;
import java.time.Instant;
import java.util.Map;

/**
 * What whoever sends knows and the database of the shop does not.
 *
 * @param pausedUntil when a provider that has not answered is asked again
 * @param sms what all shops together may still send
 */
record SendingRun(Map<ContactChannel, Instant> pausedUntil, SmsRoom sms) {}
