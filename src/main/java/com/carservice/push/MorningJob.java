package com.carservice.push;

import com.carservice.appointment.WorkingDays;
import com.carservice.message.DueVehicles;
import com.carservice.shop.ActiveShop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tells colleagues in the morning that there is something for them today, once and on the clock of their shop (ADR 0023). A
 * server that was down until ten sends none that day.
 */
@Component
class MorningJob {

    private static final int FROM_HOUR = 8;
    private static final int TO_HOUR = 10;

    /** A phone that is switched on tomorrow must not show the one of today. */
    private static final Duration KEPT_FOR = Duration.ofHours(4);

    private final MorningNotices notices;
    private final WorkingDays workingDays;
    private final DueVehicles dueVehicles;
    private final Notifier notifier;
    private final ShopRepository shops;
    private final Clock clock;

    MorningJob(
            MorningNotices notices,
            WorkingDays workingDays,
            DueVehicles dueVehicles,
            Notifier notifier,
            ShopRepository shops,
            Clock clock) {
        this.notices = notices;
        this.workingDays = workingDays;
        this.dueVehicles = dueVehicles;
        this.notifier = notifier;
        this.shops = shops;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.push.morning-cron}")
    void tellEverybody() {
        for (ActiveShop shop : shops.findActive()) {
            if (isMorningIn(shop)) {
                // One piece of work, however many they are: of a shop only some can wait.
                notifier.whenItIsItsTurn(shop.id(), () -> tellThoseOf(shop));
            }
        }
    }

    private void tellThoseOf(ActiveShop shop) {
        LocalDate today = LocalDate.now(clock.withZone(shop.timeZone()));
        // Asked again, because it may have waited for others.
        if (!isMorningIn(shop)) {
            return;
        }
        for (EarlyColleague colleague : notices.findWaiting(today)) {
            // Moved on also if they have nothing. What is booked for them later brings a sentence of its own.
            if (notices.moveOn(colleague.id(), today) == 1 && hasSomethingToday(shop.id(), colleague)) {
                notifier.tell(shop.id(), colleague.id(), PushText.MORNING, "/today", KEPT_FOR);
            }
        }
    }

    private boolean hasSomethingToday(UUID shopId, EarlyColleague colleague) {
        if (workingDays.isAway(colleague.id())) {
            return false;
        }
        if (colleague.role() == Role.MECHANIC) {
            return workingDays.hasVisits(shopId, colleague.id());
        }
        return workingDays.hasVisits(shopId, null)
                || workingDays.isShopOpen(shopId) && dueVehicles.countToCall(shopId) > 0;
    }

    private boolean isMorningIn(ActiveShop shop) {
        int hour = ZonedDateTime.now(clock.withZone(shop.timeZone())).getHour();
        return hour >= FROM_HOUR && hour < TO_HOUR;
    }
}
