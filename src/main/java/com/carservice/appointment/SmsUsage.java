package com.carservice.appointment;

/**
 * @param available false if the server has no provider for SMS
 * @param used parts of this month
 */
record SmsUsage(boolean available, int used, int limit) {

    static final SmsUsage NONE = new SmsUsage(false, 0, 0);
}
