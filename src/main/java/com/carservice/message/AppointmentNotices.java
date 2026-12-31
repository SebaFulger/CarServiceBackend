package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.appointment.Announcements;
import com.carservice.appointment.AppointmentSaved;
import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.customer.ContactChannel;
import com.carservice.customer.CustomerRepository;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Notes that a customer has to hear about their appointment, in the transaction that has changed it. It leaves a few minutes
 * later and says what is true by then, so people can correct themselves (ADR 0023).
 */
@Component
class AppointmentNotices {

    private static final Duration TIME_TO_CORRECT = Duration.ofMinutes(5);
    private static final Duration LONGEST_WAIT = Duration.ofDays(2);

    private final Announcements announcements;
    private final CustomerMessageRepository messages;
    private final CustomerRepository customers;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final SendingHours hours;
    private final Clock clock;

    AppointmentNotices(
            Announcements announcements,
            CustomerMessageRepository messages,
            CustomerRepository customers,
            ShopSettingsRepository settings,
            ShopRepository shops,
            SendingHours hours,
            Clock clock) {
        this.announcements = announcements;
        this.messages = messages;
        this.customers = customers;
        this.settings = settings;
        this.shops = shops;
        this.hours = hours;
        this.clock = clock;
    }

    /** One that waits already says it too. */
    @EventListener
    void note(AppointmentSaved event) {
        if (settings.find()
                .filter(chosen -> chosen.tellsAbout(NoticeKind.APPOINTMENT))
                .isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        AnnouncedVisit visit = announcements.find(event.appointmentId()).orElseThrow();
        AppointmentNews news = AppointmentNews.of(visit, now).orElse(null);
        if (news != null && isReachable(visit) && !messages.hasWaitingNotice(visit.id())) {
            Shop shop = shops.findById(event.shopId()).orElseThrow();
            var planned = new PlannedMessage(
                    visit.customerId(),
                    visit.vehicleId(),
                    MessageKind.APPOINTMENT,
                    visit.id(),
                    now.toString(),
                    LocalDate.ofInstant(news.startsAt(), shop.getTimeZone()),
                    hours.firstFrom(now.plus(TIME_TO_CORRECT), shop.getTimeZone(), MessageKind.APPOINTMENT),
                    now.plus(LONGEST_WAIT));
            messages.save(CustomerMessage.waiting(planned, ContactChannel.EMAIL, now));
        }
    }

    /** Whoever cannot be written to is called. */
    private boolean isReachable(AnnouncedVisit visit) {
        return visit.customerId() != null
                && visit.vehicleId() != null
                && customers
                        .findById(visit.customerId())
                        .filter(customer -> customer.agreesToEmail()
                                && !customer.isArchived()
                                && customer.getEmail() != null
                                && !messages.isRefused(customer.getId(), customer.getEmail()))
                        .isPresent();
    }
}
