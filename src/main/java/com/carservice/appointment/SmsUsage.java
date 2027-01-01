package com.carservice.appointment;

import java.time.LocalDate;

/**
 * @param available false if the server has no provider for SMS. The other two are the true numbers all the same
 * @param used parts of this month, or of the first days of a new shop. A message has one or two
 * @param countedUntil the day of the shop from which the numbers are about a new time
 */
public record SmsUsage(boolean available, int used, int limit, LocalDate countedUntil) {}
