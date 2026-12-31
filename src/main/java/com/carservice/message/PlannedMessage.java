package com.carservice.message;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Something to tell a customer. The database keeps the first five of one shop unique.
 *
 * @param occasion which time it is
 * @param aboutOn the day it is about, for the list
 * @param dueAt when it may leave
 * @param expiresAt when it would only confuse
 */
record PlannedMessage(
        UUID customerId,
        UUID vehicleId,
        MessageKind kind,
        UUID subjectId,
        String occasion,
        LocalDate aboutOn,
        Instant dueAt,
        Instant expiresAt) {

    static PlannedMessage about(Topic topic, String occasion, LocalDate aboutOn, Instant dueAt, Instant expiresAt) {
        return new PlannedMessage(
                topic.customerId(),
                topic.vehicleId(),
                topic.kind(),
                topic.subjectId(),
                occasion,
                aboutOn,
                dueAt,
                expiresAt);
    }
}
