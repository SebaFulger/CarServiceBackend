package com.carservice.offline;

import com.carservice.common.Sha256;
import com.carservice.servicerecord.ServiceRecordResponse;
import com.carservice.servicerecord.WorkLines;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.vehicle.VehicleResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reads the copy in parts. Each method is a short transaction, whatever the phone on the other side takes. */
@Service
class OfflineCopyReader {

    private static final int MOST_VEHICLES = 5_000;
    private static final int MOST_JOBS = 500;
    private static final int MOST_TEMPLATES = 200;
    private static final int MOST_APPOINTMENTS = 200;
    private static final int DAYS_OF_WORK = 30;

    /** Today is the first of them. */
    private static final int DAYS_OF_APPOINTMENTS = 4;

    /** Counts up when a field is added to the copy. Otherwise phones would keep the old ones until something changes. */
    private static final String SHAPE = "3";

    private final OfflineCopyRepository rows;
    private final WorkLines lines;
    private final ShopRepository shops;
    private final Clock clock;

    OfflineCopyReader(OfflineCopyRepository rows, WorkLines lines, ShopRepository shops, Clock clock) {
        this.rows = rows;
        this.lines = lines;
        this.shops = shops;
        this.clock = clock;
    }

    /**
     * Made of every row with its version, and not of the newest time: a transaction that began earlier can end later, and
     * a row that is erased leaves no time behind. It is about all vehicles and customers, also those that the limit leaves
     * out. So now and then a phone gets the same copy again, but never misses a change. The day is in it because the copy
     * promises the appointments of today and the next days, and that is another promise tomorrow.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    String stateOf(UUID shopId) {
        Shop shop = shops.findById(shopId).orElseThrow();
        String rowsAndVersions = Stream.of(
                        rows.sumUpVehicles(),
                        rows.sumUpCustomers(),
                        rows.sumUpWork(firstDayOfWork(shop)),
                        rows.sumUpTemplates(),
                        rows.sumUpNames(),
                        shop.today(clock),
                        rows.sumUpAppointments(startOfDay(shop, 0), startOfDay(shop, DAYS_OF_APPOINTMENTS)))
                .map(String::valueOf)
                .collect(Collectors.joining(" ", SHAPE + " ", ""));
        return Sha256.hex(rowsAndVersions);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    OfflineCopyStart start(UUID shopId) {
        Shop shop = shops.findById(shopId).orElseThrow();
        List<UUID> vehicles = rows.findVehicles(Limit.of(MOST_VEHICLES + 1));
        List<UUID> work = rows.findWork(firstDayOfWork(shop), Limit.of(MOST_JOBS + 1));
        List<UUID> templates = rows.findTemplates(Limit.of(MOST_TEMPLATES + 1));
        List<UUID> appointments = rows.findAppointments(
                startOfDay(shop, 0), startOfDay(shop, DAYS_OF_APPOINTMENTS), Limit.of(MOST_APPOINTMENTS + 1));
        boolean complete = vehicles.size() <= MOST_VEHICLES
                && work.size() <= MOST_JOBS
                && templates.size() <= MOST_TEMPLATES
                && appointments.size() <= MOST_APPOINTMENTS;
        return new OfflineCopyStart(
                complete,
                first(MOST_VEHICLES, vehicles),
                first(MOST_JOBS, work),
                first(MOST_TEMPLATES, templates),
                first(MOST_APPOINTMENTS, appointments));
    }

    @Transactional(readOnly = true)
    List<VehicleResponse> readVehicles(Collection<UUID> ids) {
        return rows.readVehicles(ids).stream()
                .map(row -> VehicleResponse.from(row.vehicle(), row.owner()))
                .toList();
    }

    /** With one view of the database, so that no total is from before a change and its lines from after it. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<ServiceRecordResponse> readServiceRecords(Collection<UUID> ids) {
        return lines.addTo(rows.readWork(ids));
    }

    private LocalDate firstDayOfWork(Shop shop) {
        return shop.today(clock).minusDays(DAYS_OF_WORK);
    }

    private Instant startOfDay(Shop shop, int daysFromToday) {
        return shop.today(clock)
                .plusDays(daysFromToday)
                .atStartOfDay(shop.getTimeZone())
                .toInstant();
    }

    private static List<UUID> first(int most, List<UUID> ids) {
        return ids.subList(0, Math.min(most, ids.size()));
    }
}
