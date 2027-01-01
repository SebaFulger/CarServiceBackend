package com.carservice.appointment;

import java.util.UUID;

/** How many SMS a shop has used. Whoever sends them knows, and stands above this package. */
public interface SmsCount {

    /** Of this month, on the calendar of the shop. The caller has opened the scope of the shop. */
    SmsUsage usageOf(UUID shopId);
}
