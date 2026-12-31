package com.carservice.message;

import static java.util.stream.Collectors.groupingBy;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** What customers have heard of the things that are due. Put together in memory from one plain query (ADR 0027). */
final class TellingHistory {

    /** Maintenance of a type, whenever it was done last. */
    private record Work(UUID customerId, UUID vehicleId, UUID jobTemplateId) {

        static Work of(Topic topic) {
            return new Work(topic.customerId(), topic.vehicleId(), topic.subjectId());
        }
    }

    private final Map<Topic, List<PastMessage>> byTopic;
    private final Map<Work, List<PastMessage>> maintenance;

    TellingHistory(List<PastMessage> messages) {
        this.byTopic = messages.stream().collect(groupingBy(PastMessage::topic));
        this.maintenance = messages.stream()
                .filter(message -> message.topic().kind() == MessageKind.MAINTENANCE)
                .collect(groupingBy(message -> Work.of(message.topic())));
    }

    /** Whether the shop can count on it. Of a message without an answer it cannot, so somebody should call. */
    boolean knows(Topic topic) {
        return about(topic).stream().anyMatch(PastMessage::isHeard);
    }

    /** One that has arrived for certain comes before one that nobody knows about, and then the last one counts. */
    Optional<ToldResponse> lastTold(Topic topic) {
        return about(topic).stream()
                .filter(message -> message.isHeard() || message.status() == MessageStatus.UNKNOWN)
                .max(Comparator.comparing(PastMessage::isHeard).thenComparing(PastMessage::dueAt))
                .map(PastMessage::told);
    }

    boolean wasCalledAbout(Topic topic) {
        return about(topic).stream().anyMatch(PastMessage::isCall);
    }

    boolean has(Topic topic, String occasion) {
        return about(topic).stream().anyMatch(message -> message.occasion().equals(occasion));
    }

    /** About this work on this vehicle, also from before it was done the last time. */
    boolean heardOfWorkSince(Topic topic, Instant since) {
        return maintenance.getOrDefault(Work.of(topic), List.of()).stream()
                .anyMatch(message -> message.mayBeHeard() && message.dueAt().isAfter(since));
    }

    private List<PastMessage> about(Topic topic) {
        return byTopic.getOrDefault(topic, List.of());
    }
}
