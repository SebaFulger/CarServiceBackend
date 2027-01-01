package com.carservice.message;

import com.carservice.appointment.NoticeKind;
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

    private final DueRepository due;
    private final Channels channels;

    DueItems(DueRepository due, Channels channels) {
        this.due = due;
        this.channels = channels;
    }

    /** For people who call. The earliest first. */
    List<DueItem> find(NoticeKind kind, LocalDate from, LocalDate to) {
        return find(kind, from, to, null, false);
    }

    /** @param onlyReachable whether to leave out customers who get no messages */
    List<DueItem> findToTell(NoticeKind kind, LocalDate from, LocalDate to, boolean onlyReachable) {
        return find(kind, from, to, null, onlyReachable);
    }

    List<DueItem> findOf(UUID vehicleId, NoticeKind kind, LocalDate from, LocalDate to) {
        return find(kind, from, to, vehicleId, false);
    }

    private List<DueItem> find(
            NoticeKind kind, LocalDate from, LocalDate to, @Nullable UUID vehicleId, boolean onlyReachable) {
        boolean withSms = channels.haveSms();
        return switch (kind) {
            case INSPECTION -> due.findInspections(from, to, vehicleId, onlyReachable, withSms, MOST);
            case INSURANCE -> due.findInsurances(from, to, vehicleId, onlyReachable, withSms, MOST);
            case ROAD_TAX -> due.findRoadTaxes(from, to, vehicleId, onlyReachable, withSms, MOST);
            case MAINTENANCE -> due.findMaintenance(from, to, vehicleId, onlyReachable, withSms, MOST);
            case APPOINTMENT -> List.of();
        };
    }
}
