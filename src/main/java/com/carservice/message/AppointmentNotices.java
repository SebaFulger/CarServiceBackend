package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.appointment.Announcements;
import com.carservice.appointment.AppointmentSaved;
import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.customer.CustomerRepository;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Notes that a customer has to hear about their appointment, in the transaction that has changed it. It leaves a few minutes
 * later and says what is true by then, so people can correct themselves (ADR 0023).
 */
@Component
class AppointmentNotices {

    private final Announcements announcements;
    private final CustomerMessageRepository messages;
    private final CustomerRepository customers;
    private final Channels channels;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final WhatToTell whatToTell;
    private final Clock clock;

    AppointmentNotices(
            Announcements announcements,
            CustomerMessageRepository messages,
            CustomerRepository customers,
            Channels channels,
            ShopSettingsRepository settings,
            ShopRepository shops,
            WhatToTell whatToTell,
            Clock clock) {
        this.announcements = announcements;
        this.messages = messages;
        this.customers = customers;
        this.channels = channels;
        this.settings = settings;
        this.shops = shops;
        this.whatToTell = whatToTell;
        this.clock = clock;
    }

    /**
     * One that waits already says it too, as long as it goes to the same customer about the same car and leaves in time.
     * Otherwise it is dropped now, so that nobody counts on it.
     */
    @EventListener
    void note(AppointmentSaved event) {
        if (settings.find()
                .filter(chosen -> chosen.tellsAbout(NoticeKind.APPOINTMENT))
                .isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        Shop shop = shops.findById(event.shopId()).orElseThrow();
        if (!shop.mayWriteToCustomers()) {
            return;
        }
        AnnouncedVisit visit = announcements.find(event.appointmentId()).orElseThrow();
        CustomerMessage waiting = messages.findAndLockWaitingNotice(visit.id()).orElse(null);
        if (waiting != null) {
            PlannedMessage same = whatToTell
                    .announce(visit, shop, waiting.getDueAt(), now)
                    .filter(waiting::goesTo)
                    .orElse(null);
            if (same != null) {
                waiting.follow(same);
                return;
            }
            waiting.skip(MessageReason.CHANGED);
            // The database lets only one wait for an appointment, and Hibernate would write the new one first.
            messages.flush();
        }
        PlannedMessage notice = whatToTell
                .announce(visit, shop, whatToTell.noticeLeavesAt(shop, now), now)
                .orElse(null);
        Reach reach = findReach(visit).orElse(null);
        if (notice != null && reach != null) {
            messages.save(CustomerMessage.waiting(notice, reach.expected(false), now));
        }
    }

    /** Whoever cannot be written to is called. */
    private Optional<Reach> findReach(AnnouncedVisit visit) {
        if (visit.customerId() == null || visit.vehicleId() == null) {
            return Optional.empty();
        }
        return customers
                .findById(visit.customerId())
                .filter(customer -> !customer.isArchived())
                .map(channels::reachOf)
                .filter(Reach::isWorthTrying);
    }
}
