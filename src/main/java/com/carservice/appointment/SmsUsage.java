package com.carservice.appointment;

/**
 * @param available false if the server has no provider for SMS. The other two are the true numbers all the same
 * @param used parts of this month. A message has one or two
 */
public record SmsUsage(boolean available, int used, int limit) {}
