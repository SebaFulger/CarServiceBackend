package com.carservice.message;

import com.carservice.customer.ContactChannel;
import java.time.Instant;
import java.util.Map;

/**
 * What whoever sends knows and the database of the shop does not.
 *
 * @param pausedUntil when a provider that has not answered is asked again
 * @param smsPartsLeft how many all shops together may still send today
 */
record SendingRun(Map<ContactChannel, Instant> pausedUntil, int smsPartsLeft) {}
