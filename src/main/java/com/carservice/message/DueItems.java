package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import com.carservice.maintenance.MaintenanceRules;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/** What vehicles need. The list of whom to call, the planner and whoever sends a message all ask here. */
@Component
class DueItems {

    /**
     * Of each kind. More than twice what a shop with 10,000 vehicles has. Ten requests at once, which is what the connections to
     * the database allow, have to fit into the memory that all shops share.
     */
    private static final Limit MOST = Limit.of(5_000);

    private static final Limit MOST_OF_A_VEHICLE = Limit.of(MaintenanceRules.MOST_OF_A_VEHICLE);

    private final DueRepository due;
    private final Channels channels;

    DueItems(DueRepository due, Channels channels) {
        this.due = due;
        this.channels = channels;
    }

    /** For people who call. The earliest first. */
    List<DueItem> find(NoticeKind kind, LocalDate from, LocalDate to) {
        return find(kind, from, to, null, false, MOST);
    }

    /** @param onlyReachable whether to leave out customers who get no messages */
    List<DueItem> findToTell(NoticeKind kind, LocalDate from, LocalDate to, boolean onlyReachable) {
        return find(kind, from, to, null, onlyReachable, MOST);
    }

    /** Of one vehicle, as many as its page shows. */
    List<DueItem> findOf(UUID vehicleId, NoticeKind kind, LocalDate from, LocalDate to) {
        return find(kind, from, to, vehicleId, false, MOST_OF_A_VEHICLE);
    }

    private List<DueItem> find(
            NoticeKind kind,
            LocalDate from,
            LocalDate to,
            @Nullable UUID vehicleId,
            boolean onlyReachable,
            Limit most) {
        boolean withSms = channels.haveSms();
        return switch (kind) {
            case INSPECTION -> due.findInspections(from, to, vehicleId, onlyReachable, withSms, most);
            case INSURANCE -> due.findInsurances(from, to, vehicleId, onlyReachable, withSms, most);
            case ROAD_TAX -> due.findRoadTaxes(from, to, vehicleId, onlyReachable, withSms, most);
            case MAINTENANCE -> due.findMaintenance(from, to, vehicleId, onlyReachable, withSms, most);
            case APPOINTMENT -> List.of();
        };
    }
}
