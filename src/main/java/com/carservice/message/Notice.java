package com.carservice.message;

/**
 * A change of an appointment that its customer hears of.
 *
 * @param waits whether the one that is there already says it
 */
record Notice(AppointmentNews news, PlannedMessage message, boolean waits) {}
