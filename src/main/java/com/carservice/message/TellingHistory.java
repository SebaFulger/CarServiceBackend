package com.carservice.message;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toSet;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** What customers have heard of some things that are due, as {@link PastMessages} has found it. */
final class TellingHistory {

    /** Nobody hears of the same work on the same vehicle more often than this. In days of the shop, whatever the hour. */
    static final int DAYS_BETWEEN_TWO_ABOUT_ONE_WORK = 60;

    private final Map<Topic, List<PastMessage>> byTopic;
    private final Map<WorkOfVehicle, Instant> workToldAt;

    /** @param workToldAt when customers heard last of work, or will, also from before it was done the last time */
    TellingHistory(List<PastMessage> messages, Map<WorkOfVehicle, Instant> workToldAt) {
        this.byTopic = messages.stream().collect(groupingBy(PastMessage::topic));
        this.workToldAt = workToldAt;
    }

    /** Who has a message that waits. Whether it leaves depends on them. */
    Set<UUID> customersWithWaiting() {
        return byTopic.values().stream()
                .flatMap(List::stream)
                .filter(PastMessage::isWaiting)
                .map(message -> message.topic().customerId())
                .collect(toSet());
    }

    /**
     * Whether the shop can count on it. Of a message without an answer it cannot, so somebody should call.
     *
     * @param waitingLeaves whether one that waits does. If it will be dropped, somebody should call now
     */
    boolean knows(Topic topic, boolean waitingLeaves) {
        return about(topic).stream().anyMatch(message -> message.isHeard(waitingLeaves));
    }

    /** One that has arrived for certain comes before one that nobody knows about, and then the last one counts. */
    Optional<ToldResponse> lastTold(Topic topic, boolean waitingLeaves) {
        return about(topic).stream()
                .filter(message -> message.isHeard(waitingLeaves) || message.status() == MessageStatus.UNKNOWN)
                .max(Comparator.<PastMessage, Boolean>comparing(message -> message.isHeard(waitingLeaves))
                        .thenComparing(PastMessage::dueAt))
                .map(PastMessage::told);
    }

    boolean wasCalledAbout(Topic topic) {
        return about(topic).stream().anyMatch(PastMessage::isCall);
    }

    boolean has(Topic topic, String occasion) {
        return about(topic).stream().anyMatch(message -> message.occasion().equals(occasion));
    }

    boolean heardOfWorkLately(Topic topic, LocalDate today, ZoneId zone) {
        if (topic.kind() != MessageKind.MAINTENANCE) {
            return false;
        }
        Instant last = workToldAt.get(new WorkOfVehicle(topic.vehicleId(), topic.subjectId()));
        return last != null
                && LocalDate.ofInstant(last, zone)
                        .plusDays(DAYS_BETWEEN_TWO_ABOUT_ONE_WORK)
                        .isAfter(today);
    }

    private List<PastMessage> about(Topic topic) {
        return byTopic.getOrDefault(topic, List.of());
    }
}
