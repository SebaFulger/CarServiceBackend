package com.carservice.appointment;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/**
 * The settings of a shop that only an owner changes. Not on the shop itself, whose row nearly every request reads or locks.
 * The opening hours are rows of their own, and this one has the version for all.
 */
@Entity
@Table(name = "shop_settings")
public class ShopSettings extends BusinessEntity {

    /** Of a shop that has none yet. */
    static final int NEVER_SAVED = -1;

    private boolean notifyAppointments;
    private boolean notifyInspection;
    private boolean notifyInsurance;
    private boolean notifyRoadTax;
    private boolean notifyMaintenance;

    /** Set by restore.sh: what is due now may have been sent after the backup. */
    private boolean messagesHeld;

    protected ShopSettings() {}

    void change(Collection<NoticeKind> notices, Instant now) {
        this.notifyAppointments = notices.contains(NoticeKind.APPOINTMENT);
        this.notifyInspection = notices.contains(NoticeKind.INSPECTION);
        this.notifyInsurance = notices.contains(NoticeKind.INSURANCE);
        this.notifyRoadTax = notices.contains(NoticeKind.ROAD_TAX);
        this.notifyMaintenance = notices.contains(NoticeKind.MAINTENANCE);
        touch(now);
    }

    /** What customers who have agreed get messages about. */
    public boolean tellsAbout(NoticeKind kind) {
        return switch (kind) {
            case APPOINTMENT -> notifyAppointments;
            case INSPECTION -> notifyInspection;
            case INSURANCE -> notifyInsurance;
            case ROAD_TAX -> notifyRoadTax;
            case MAINTENANCE -> notifyMaintenance;
        };
    }

    public List<NoticeKind> notices() {
        return Stream.of(NoticeKind.values()).filter(this::tellsAbout).toList();
    }

    public boolean areMessagesHeld() {
        return messagesHeld;
    }
}
