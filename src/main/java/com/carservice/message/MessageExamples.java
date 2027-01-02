package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import com.carservice.mail.CustomerEmail;
import com.carservice.message.MessageExamplesResponse.Example;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Every sentence there is, written like a real one about a vehicle that nobody has, so that owners see what they agree to. */
@Service
class MessageExamples {

    private static final String PLATE = "B123ABC";
    private static final int KILOMETRES = 152_500;
    private static final int DAYS_AHEAD = 30;
    private static final int DAYS_OVERDUE = 5;
    private static final LocalTime TIME = LocalTime.of(10, 0);

    /** As long as a real one, and it leads nowhere. */
    private static final String TOKEN = "x".repeat(22);

    private static final UUID NOBODY = new UUID(0, 0);

    private record Written(NoticeKind notice, Sentence sentence) {}

    private final MessageWriter writer;
    private final ShopRepository shops;
    private final Clock clock;

    MessageExamples(MessageWriter writer, ShopRepository shops, Clock clock) {
        this.writer = writer;
        this.shops = shops;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    MessageExamplesResponse of(SignedInUser me) {
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        LocalDate today = shop.today(clock);
        String link = writer.linkWith(TOKEN);
        List<Example> examples = Stream.concat(aboutAppointments(today, shop), aboutVehicles(today, shop))
                .map(written -> {
                    CustomerEmail email = writer.asEmail(written.sentence(), "", link, shop);
                    Sms sms = writer.asSms(written.sentence(), "", link, shop);
                    return new Example(written.notice(), email.subject(), email.text(), sms.text());
                })
                .toList();
        return new MessageExamplesResponse(writer.senderNameOf(shop), examples);
    }

    private Stream<Written> aboutAppointments(LocalDate today, Shop shop) {
        ZoneId zone = shop.getTimeZone();
        Instant startsAt = today.plusDays(DAYS_AHEAD).atTime(TIME).atZone(zone).toInstant();
        return Stream.of(
                        MessageText.APPOINTMENT_CONFIRMED,
                        MessageText.APPOINTMENT_MOVED,
                        MessageText.APPOINTMENT_CANCELLED,
                        MessageText.APPOINTMENT_TOMORROW)
                .map(text -> new Written(NoticeKind.APPOINTMENT, writer.tellOf(text, startsAt, PLATE, shop)));
    }

    private Stream<Written> aboutVehicles(LocalDate today, Shop shop) {
        LocalDate ahead = today.plusDays(DAYS_AHEAD);
        return Stream.of(
                paper(MessageKind.INSPECTION, ahead, today, shop),
                paper(MessageKind.INSURANCE, ahead, today, shop),
                paper(MessageKind.ROAD_TAX, ahead, today, shop),
                work(ahead, null, 0, today, shop),
                work(null, KILOMETRES, 0, today, shop),
                work(ahead, KILOMETRES, 0, today, shop),
                work(today.minusDays(DAYS_OVERDUE), null, 0, today, shop),
                work(null, KILOMETRES, KILOMETRES, today, shop));
    }

    private Written paper(MessageKind kind, LocalDate expiresOn, LocalDate today, Shop shop) {
        return about(new DueItem(NOBODY, NOBODY, kind, expiresOn), 0, today, shop);
    }

    private Written work(
            @Nullable LocalDate byMonths, @Nullable Integer dueKm, int mileageKm, LocalDate today, Shop shop) {
        String type = writer.exampleOfWork(shop.getLanguage());
        return about(
                new DueItem(NOBODY, NOBODY, byMonths == null ? today : byMonths, byMonths, dueKm, NOBODY, type, today),
                mileageKm,
                today,
                shop);
    }

    private Written about(DueItem item, int mileageKm, LocalDate today, Shop shop) {
        return new Written(item.kind(), writer.remindOf(item, PLATE, mileageKm, today, shop));
    }
}
