package com.carservice.appointment;

import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What is in the calendar today, on the clock of the shop. The caller has opened its scope. */
@Service
@Transactional(readOnly = true)
public class WorkingDays {

    /** And a day more, for the clocks. */
    private static final Duration LONGEST_TIME_OFF = Duration.ofDays(TimeOffService.MOST_DAYS + 1);

    private final AppointmentRepository appointments;
    private final TimeOffRepository timeOff;
    private final ShopSettingsRepository settings;
    private final OpeningDayRepository days;
    private final ShopRepository shops;
    private final Clock clock;

    WorkingDays(
            AppointmentRepository appointments,
            TimeOffRepository timeOff,
            ShopSettingsRepository settings,
            OpeningDayRepository days,
            ShopRepository shops,
            Clock clock) {
        this.appointments = appointments;
        this.timeOff = timeOff;
        this.settings = settings;
        this.days = days;
        this.shops = shops;
        this.clock = clock;
    }

    /**
     * Whether somebody is expected, or already there.
     *
     * @param mechanicId null for an appointment of anybody, or of nobody yet
     */
    public boolean hasVisits(UUID shopId, @Nullable UUID mechanicId) {
        Shop shop = shops.findById(shopId).orElseThrow();
        Slot today = Slot.ofDays(shop.today(clock), shop.today(clock), shop.getTimeZone());
        return appointments.existsToDo(today.startsAt(), today.endsAt(), mechanicId);
    }

    public boolean isAway(UUID colleague) {
        return hasTimeOff(colleague);
    }

    /** By its hours, and not closed for the day. */
    public boolean isShopOpen(UUID shopId) {
        Shop shop = shops.findById(shopId).orElseThrow();
        List<OpeningHours> hours = settings.find().isEmpty()
                ? OpeningHours.USUAL
                : days.findAllByOrderByWeekday().stream().map(OpeningDay::hours).toList();
        return hours.stream().anyMatch(day -> day.weekday() == shop.today(clock).getDayOfWeek()) && !hasTimeOff(null);
    }

    /** @param colleague null for the whole shop */
    private boolean hasTimeOff(@Nullable UUID colleague) {
        Instant now = clock.instant();
        return timeOff.existsAt(now.minus(LONGEST_TIME_OFF), now, colleague);
    }
}
