package com.carservice.message;

import static java.util.stream.Collectors.groupingBy;

import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopSettings;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.common.paging.PageResponse;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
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

    /** An id by its text, as PostgreSQL has it. {@link UUID#compareTo} takes half of them for negative. */
    private static final Comparator<DueItem> THE_EARLIEST_FIRST = Comparator.comparing(DueItem::dueOn)
            .thenComparing(item -> item.vehicleId().toString());

    private final DueItems items;
    private final DueRepository due;
    private final PastMessages pastMessages;
    private final Channels channels;
    private final Barriers barriers;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final Clock clock;

    DueVehicles(
            DueItems items,
            DueRepository due,
            PastMessages pastMessages,
            Channels channels,
            Barriers barriers,
            ShopSettingsRepository settings,
            ShopRepository shops,
            Clock clock) {
        this.items = items;
        this.due = due;
        this.pastMessages = pastMessages;
        this.channels = channels;
        this.barriers = barriers;
        this.settings = settings;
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
        Map<UUID, List<DueItem>> byVehicle = findAll(me.shopId());
        if (told != null) {
            keepOnly(told, byVehicle, me.shopId());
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
        TellingHistory history = pastMessages.about(
                shown.stream().flatMap(id -> byVehicle.get(id).stream()).toList());
        Predicate<DueItem> waitingLeaves = waitingLeaves(history, me.shopId());
        List<DueVehicleResponse> answers = shown.stream()
                .map(id -> DueVehicleResponse.from(rows.get(id), byVehicle.get(id), history, waitingLeaves))
                .toList();
        return PageResponse.from(new PageImpl<>(answers, page, byVehicle.size()));
    }

    /** How many are in the list of whom to call. The caller has opened the scope of the shop. */
    @Transactional(readOnly = true)
    public int countToCall(UUID shopId) {
        Map<UUID, List<DueItem>> byVehicle = findAll(shopId);
        keepOnly(false, byVehicle, shopId);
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

    private void keepOnly(boolean told, Map<UUID, List<DueItem>> byVehicle, UUID shopId) {
        TellingHistory history = pastMessages.about(
                byVehicle.values().stream().flatMap(List::stream).toList());
        Predicate<DueItem> waitingLeaves = waitingLeaves(history, shopId);
        byVehicle
                .values()
                .removeIf(needs ->
                        told != needs.stream().allMatch(item -> history.knows(item.topic(), waitingLeaves.test(item))));
    }

    /**
     * Whether a message that waits about something leaves, as things are now. It waits at night and over a Sunday, and meanwhile
     * a consent can end. Looks only at those customers for whom one waits.
     */
    private Predicate<DueItem> waitingLeaves(TellingHistory history, UUID shopId) {
        Set<UUID> customers = history.customersWithWaiting();
        if (customers.isEmpty()) {
            return item -> false;
        }
        Shop shop = shops.findById(shopId).orElseThrow();
        ShopSettings chosen = settings.find().orElse(null);
        Map<UUID, Reach> reaches = channels.reachOf(customers);
        return item -> {
            Reach reach = reaches.get(item.topic().customerId());
            return reach != null
                    && barriers.wayOf(shop, chosen, reach, item.kind()).isOpen();
        };
    }

    /** By vehicle, the earliest first. */
    private Map<UUID, List<DueItem>> findAll(UUID shopId) {
        LocalDate today = shops.findById(shopId).orElseThrow().today(clock);
        return kinds().flatMap(
                        kind -> items.find(kind, today.minusDays(DAYS_OVERDUE), today.plusDays(DAYS_AHEAD)).stream())
                .sorted(Comparator.comparing(DueItem::dueOn))
                .collect(groupingBy(DueItem::vehicleId));
    }

    private static Stream<NoticeKind> kinds() {
        return Arrays.stream(NoticeKind.values());
    }
}
