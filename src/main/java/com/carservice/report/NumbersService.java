package com.carservice.report;

import com.carservice.common.time.Days;
import com.carservice.message.DueVehicles;
import com.carservice.report.WorkReportResponse.Month;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** What is to do in the shop today, and what was done (ADR 0027). */
@Service
class NumbersService {

    private static final int MOST_DAYS = 366;
    private static final Limit TEN = Limit.of(10);

    private final WorkNumbers work;
    private final DueVehicles dueVehicles;
    private final ShopRepository shops;
    private final Clock clock;

    NumbersService(WorkNumbers work, DueVehicles dueVehicles, ShopRepository shops, Clock clock) {
        this.work = work;
        this.dueVehicles = dueVehicles;
        this.shops = shops;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    TodayResponse today(SignedInUser me) {
        LocalDate today = shops.findById(me.shopId()).orElseThrow().today(clock);
        boolean mechanic = me.role() == Role.MECHANIC;
        return new TodayResponse(
                today,
                work.countOpen(mechanic ? me.userId() : null),
                dueVehicles.countToCall(me.shopId()),
                mechanic ? null : monthUntil(today),
                mechanic ? null : monthUntil(today.minusMonths(1)));
    }

    /** With one view of the database, or a job saved meanwhile could be in the total and not in its month. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    WorkReportResponse report(LocalDate from, LocalDate to) {
        Days.requirePeriod(from, to, MOST_DAYS);
        JobsAndTotal all = work.addUp(from, to);
        return new WorkReportResponse(
                from,
                to,
                all.jobs(),
                all.total(),
                months(from, to),
                work.findMostCommonTypes(from, to, TEN),
                work.countWithoutType(from, to),
                work.findBestCustomers(from, to, TEN));
    }

    private JobsAndTotal monthUntil(LocalDate day) {
        return work.addUp(day.withDayOfMonth(1), day);
    }

    private List<Month> months(LocalDate from, LocalDate to) {
        Map<YearMonth, Month> withWork =
                work.addUpMonths(from, to).stream().collect(Collectors.toMap(Month::month, Function.identity()));
        YearMonth afterwards = YearMonth.from(to).plusMonths(1);
        return Stream.iterate(YearMonth.from(from), month -> month.isBefore(afterwards), month -> month.plusMonths(1))
                .map(month -> withWork.getOrDefault(month, Month.withoutWork(month)))
                .toList();
    }
}
