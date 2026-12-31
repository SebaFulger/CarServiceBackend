package com.carservice.message;

import static java.util.stream.Collectors.groupingBy;

import com.carservice.common.paging.PageResponse;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Limit;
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

    /** Of each kind. About ten times what a shop with 10,000 vehicles has, so that no shop fills the memory of all. */
    private static final Limit MOST = Limit.of(20_000);

    /** An id by its text, as PostgreSQL has it. {@link UUID#compareTo} takes half of them for negative. */
    private static final Comparator<DueItem> THE_EARLIEST_FIRST = Comparator.comparing(DueItem::dueOn)
            .thenComparing(item -> item.vehicleId().toString());

    private final DueRepository due;
    private final ShopRepository shops;
    private final Clock clock;

    DueVehicles(DueRepository due, ShopRepository shops, Clock clock) {
        this.due = due;
        this.shops = shops;
        this.clock = clock;
    }

    /** With one view of the database, or a vehicle could be gone between the days and its name. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    PageResponse<DueVehicleResponse> list(SignedInUser me, Pageable page) {
        Map<UUID, List<DueItem>> byVehicle = findAll(me);
        List<UUID> shown = byVehicle.values().stream()
                .map(List::getFirst)
                .sorted(THE_EARLIEST_FIRST)
                .skip(page.getOffset())
                .limit(page.getPageSize())
                .map(DueItem::vehicleId)
                .toList();
        Map<UUID, DueVehicleRow> rows = due.read(shown).stream()
                .collect(Collectors.toMap(row -> row.vehicle().id(), Function.identity()));
        List<DueVehicleResponse> items = shown.stream()
                .map(id -> DueVehicleResponse.from(rows.get(id), byVehicle.get(id)))
                .toList();
        return PageResponse.from(new PageImpl<>(items, page, byVehicle.size()));
    }

    /** How many are in the list. */
    @Transactional(readOnly = true)
    public int count(SignedInUser me) {
        return findAll(me).size();
    }

    /** By vehicle, the earliest first. */
    private Map<UUID, List<DueItem>> findAll(SignedInUser me) {
        LocalDate today = shops.findById(me.shopId()).orElseThrow().today(clock);
        LocalDate from = today.minusDays(DAYS_OVERDUE);
        LocalDate to = today.plusDays(DAYS_AHEAD);
        return Stream.of(
                        due.findInspections(from, to, MOST),
                        due.findInsurances(from, to, MOST),
                        due.findRoadTaxes(from, to, MOST),
                        due.findMaintenance(from, to, MOST))
                .flatMap(List::stream)
                .sorted(Comparator.comparing(DueItem::dueOn))
                .collect(groupingBy(DueItem::vehicleId));
    }
}
