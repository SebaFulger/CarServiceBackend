package com.carservice.message;

import static java.util.stream.Collectors.groupingBy;

import com.carservice.appointment.NoticeKind;
import com.carservice.common.paging.PageResponse;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Whom to call: the vehicles that need something soon, or needed it lately. Put together in memory (ADR 0027). */
@Service
public class DueVehicles {

    private static final int DAYS_AHEAD = 30;
    private static final int DAYS_OVERDUE = 60;

    /** What was said before that is about something else by now, or long forgotten. */
    static final Duration HISTORY = Duration.ofDays(120);

    /** An id by its text, as PostgreSQL has it. {@link UUID#compareTo} takes half of them for negative. */
    private static final Comparator<DueItem> THE_EARLIEST_FIRST = Comparator.comparing(DueItem::dueOn)
            .thenComparing(item -> item.vehicleId().toString());

    private final DueItems items;
    private final DueRepository due;
    private final CustomerMessageRepository messages;
    private final ShopRepository shops;
    private final Clock clock;

    DueVehicles(
            DueItems items, DueRepository due, CustomerMessageRepository messages, ShopRepository shops, Clock clock) {
        this.items = items;
        this.due = due;
        this.messages = messages;
        this.shops = shops;
        this.clock = clock;
    }

    /**
     * With one view of the database, or a vehicle could be gone between the days and its name.
     *
     * @param told whether the customer knows of everything, or null for all vehicles
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    PageResponse<DueVehicleResponse> list(SignedInUser me, @Nullable Boolean told, Pageable page) {
        Map<UUID, List<DueItem>> byVehicle = findAll(me);
        if (told != null) {
            keepOnly(told, byVehicle);
        }
        List<UUID> shown = byVehicle.values().stream()
                .map(List::getFirst)
                .sorted(THE_EARLIEST_FIRST)
                .skip(page.getOffset())
                .limit(page.getPageSize())
                .map(DueItem::vehicleId)
                .toList();
        Map<UUID, DueVehicleRow> rows = due.read(shown).stream()
                .collect(Collectors.toMap(row -> row.vehicle().id(), Function.identity()));
        var history = new TellingHistory(messages.findPastOf(shown, startOfHistory()));
        List<DueVehicleResponse> answers = shown.stream()
                .map(id -> DueVehicleResponse.from(rows.get(id), byVehicle.get(id), history))
                .toList();
        return PageResponse.from(new PageImpl<>(answers, page, byVehicle.size()));
    }

    /** How many are in the list of whom to call. */
    @Transactional(readOnly = true)
    public int countToCall(SignedInUser me) {
        Map<UUID, List<DueItem>> byVehicle = findAll(me);
        keepOnly(false, byVehicle);
        return byVehicle.size();
    }

    /** All that the list shows for this vehicle, the earliest first. */
    List<DueItem> findOf(Shop shop, UUID vehicleId) {
        LocalDate today = shop.today(clock);
        return kinds().flatMap(kind ->
                        items
                                .findOf(vehicleId, kind, today.minusDays(DAYS_OVERDUE), today.plusDays(DAYS_AHEAD))
                                .stream())
                .sorted(Comparator.comparing(DueItem::dueOn))
                .toList();
    }

    private void keepOnly(boolean told, Map<UUID, List<DueItem>> byVehicle) {
        var history = new TellingHistory(messages.findPast(startOfHistory()));
        byVehicle.values().removeIf(needs -> told != needs.stream().allMatch(item -> history.knows(item.topic())));
    }

    private Instant startOfHistory() {
        return clock.instant().minus(HISTORY);
    }

    /** By vehicle, the earliest first. */
    private Map<UUID, List<DueItem>> findAll(SignedInUser me) {
        LocalDate today = shops.findById(me.shopId()).orElseThrow().today(clock);
        return kinds().flatMap(
                        kind -> items.find(kind, today.minusDays(DAYS_OVERDUE), today.plusDays(DAYS_AHEAD)).stream())
                .sorted(Comparator.comparing(DueItem::dueOn))
                .collect(groupingBy(DueItem::vehicleId));
    }

    private static Stream<NoticeKind> kinds() {
        return Arrays.stream(NoticeKind.values());
    }
}
