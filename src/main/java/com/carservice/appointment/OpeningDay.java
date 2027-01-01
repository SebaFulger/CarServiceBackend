package com.carservice.appointment;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.DayOfWeek;
import java.time.LocalTime;

/** The row of a day on which the shop is open. */
@Entity
@Table(name = "opening_hours")
class OpeningDay extends TenantOwnedEntity {

    /** From 1 for Monday, as in ISO 8601. */
    private short weekday;

    private LocalTime opens;
    private LocalTime closes;

    protected OpeningDay() {}

    OpeningDay(OpeningHours hours) {
        this.weekday = (short) hours.weekday().getValue();
        this.opens = hours.opens();
        this.closes = hours.closes();
    }

    OpeningHours hours() {
        return new OpeningHours(DayOfWeek.of(weekday), opens, closes);
    }
}
