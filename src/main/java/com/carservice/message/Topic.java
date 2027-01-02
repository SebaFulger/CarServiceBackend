package com.carservice.message;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One thing about a vehicle that its customer can hear of, whoever tells them and how often.
 *
 * @param subjectId the type of work, or for a paper the vehicle
 * @param since the day on which a paper expires, or on which the work was done last. With another day it is another thing
 */
record Topic(UUID customerId, UUID vehicleId, MessageKind kind, UUID subjectId, LocalDate since) {

    private static final String BY_PHONE = "/PHONE";

    /** Maintenance has one message, so the day is enough to name it. */
    String occasion() {
        return since.toString();
    }

    /** Papers have two. */
    String occasion(int daysBefore) {
        return since + "/" + daysBefore;
    }

    /** Apart from messages, so that a call is noted also if there was one. */
    String occasionOfCall() {
        return since + BY_PHONE;
    }

    /** Of any of the occasions above. */
    static LocalDate sinceOf(String occasion) {
        return LocalDate.parse(occasion.substring(0, LocalDate.EPOCH.toString().length()));
    }
}
