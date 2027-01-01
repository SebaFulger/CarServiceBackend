package com.carservice.message;

import static java.util.stream.Collectors.groupingBy;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** What customers have heard of some things that are due, as {@link PastMessages} has found it. */
final class TellingHistory {

    private final Map<Topic, List<PastMessage>> byTopic;
    private final Set<WorkOfVehicle> toldLately;

    /** @param toldLately work that its customer has heard of a short while ago, also from before it was done the last time */
    TellingHistory(List<PastMessage> messages, Set<WorkOfVehicle> toldLately) {
        this.byTopic = messages.stream().collect(groupingBy(PastMessage::topic));
        this.toldLately = toldLately;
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

    boolean heardOfWorkLately(Topic topic) {
        return topic.kind() == MessageKind.MAINTENANCE
                && toldLately.contains(new WorkOfVehicle(topic.vehicleId(), topic.subjectId()));
    }

    private List<PastMessage> about(Topic topic) {
        return byTopic.getOrDefault(topic, List.of());
    }
}
