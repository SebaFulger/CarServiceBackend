package com.carservice.message;

import static java.util.stream.Collectors.toMap;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Finds out what customers have heard of the things that are due now, and of nothing else. All shops share the memory, and a
 * shop can write any number of messages about one vehicle. So the database picks the few that are about the day of now: at most
 * three for each thing, whatever else was said.
 */
@Component
class PastMessages {

    private static final int VEHICLES_AT_ONCE = 1_000;

    private final CustomerMessageRepository messages;
    private final Clock clock;

    PastMessages(CustomerMessageRepository messages, Clock clock) {
        this.messages = messages;
        this.clock = clock;
    }

    /** For whoever only asks what was said. */
    TellingHistory about(Collection<DueItem> items) {
        return new TellingHistory(findAbout(items), Map.of());
    }

    /**
     * For whoever is about to say something.
     *
     * @param otherThan a message that is there already, or null
     */
    TellingHistory before(Collection<DueItem> items, @Nullable UUID otherThan) {
        Instant since = clock.instant().minus(TellingHistory.DAYS_BETWEEN_TWO_ABOUT_ONE_WORK + 1, ChronoUnit.DAYS);
        List<PastMessage> others = findAbout(items).stream()
                .filter(message -> !message.id().equals(otherThan))
                .toList();
        List<WorkToldAt> lately = inParts(
                vehiclesOf(items, MessageKind.MAINTENANCE), ids -> messages.findWorkToldSince(ids, since, otherThan));
        return new TellingHistory(
                others,
                lately.stream()
                        .collect(toMap(
                                work -> new WorkOfVehicle(work.vehicleId(), work.jobTemplateId()), WorkToldAt::at)));
    }

    private List<PastMessage> findAbout(Collection<DueItem> items) {
        List<PastMessage> found = new ArrayList<>();
        found.addAll(inParts(vehiclesOf(items, MessageKind.INSPECTION), messages::findAboutInspections));
        found.addAll(inParts(vehiclesOf(items, MessageKind.INSURANCE), messages::findAboutInsurances));
        found.addAll(inParts(vehiclesOf(items, MessageKind.ROAD_TAX), messages::findAboutRoadTaxes));
        found.addAll(inParts(vehiclesOf(items, MessageKind.MAINTENANCE), messages::findAboutMaintenance));
        return found;
    }

    private static List<UUID> vehiclesOf(Collection<DueItem> items, MessageKind kind) {
        return items.stream()
                .filter(item -> item.topic().kind() == kind)
                .map(DueItem::vehicleId)
                .distinct()
                .toList();
    }

    private static <T> List<T> inParts(List<UUID> vehicles, Function<List<UUID>, List<T>> read) {
        List<T> found = new ArrayList<>();
        for (int from = 0; from < vehicles.size(); from += VEHICLES_AT_ONCE) {
            found.addAll(read.apply(vehicles.subList(from, Math.min(from + VEHICLES_AT_ONCE, vehicles.size()))));
        }
        return found;
    }
}
