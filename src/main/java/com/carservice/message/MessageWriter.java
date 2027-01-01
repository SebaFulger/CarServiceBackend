package com.carservice.message;

import com.carservice.common.Language;
import com.carservice.common.text.Placeholders;
import com.carservice.common.text.Texts;
import com.carservice.mail.CustomerEmail;
import com.carservice.mail.PlainName;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopDetails;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Puts a message into words, in the language of the shop. Whatever a shop has typed is cleaned, so that none of it can pass
 * for an address: everybody writes through one sender, to people who have never seen us (ADR 0024).
 */
@Component
class MessageWriter {

    private static final int LONGEST_SHOP = 60;
    private static final int LONGEST_WORK = 30;

    /** A plate has room for a phone number, and no car has a seventh digit in a row. */
    private static final Pattern TOO_MANY_DIGITS = Pattern.compile("(\\p{Nd}{6}).*");

    private final Texts<MessageText> texts = new Texts<>("messages", MessageText.class);
    private final MessageProperties settings;

    MessageWriter(MessageProperties settings) {
        this.settings = settings;
    }

    /** @param mileageKm the last known one of the vehicle */
    String remindOf(DueItem item, String licensePlate, @Nullable Integer mileageKm, LocalDate today, Shop shop) {
        Language language = shop.getLanguage();
        if (item.jobTemplate() == null) {
            MessageText paper = MessageText.valueOf(item.topic().kind().name());
            return fill(
                    paper, language, Map.of("plate", plainPlate(licensePlate), "day", dayOf(item.dueOn(), language)));
        }
        boolean dayPassed = item.byMonths() != null && item.byMonths().isBefore(today);
        boolean kmPassed = item.dueKm() != null && mileageKm != null && mileageKm >= item.dueKm();
        MessageText text;
        if (dayPassed) {
            text = MessageText.MAINTENANCE_DAY_PASSED;
        } else if (kmPassed) {
            text = MessageText.MAINTENANCE_KM_PASSED;
        } else if (item.byMonths() == null) {
            text = MessageText.MAINTENANCE_BY_KM;
        } else {
            text = item.dueKm() == null ? MessageText.MAINTENANCE_BY_DAY : MessageText.MAINTENANCE_BY_DAY_OR_KM;
        }
        return fill(
                text,
                language,
                Map.of(
                        "plate",
                        plainPlate(licensePlate),
                        "work",
                        PlainName.toStrangers(item.jobTemplate().name(), LONGEST_WORK),
                        "day",
                        item.byMonths() == null ? "" : dayOf(item.byMonths(), language),
                        "km",
                        item.dueKm() == null ? "" : kilometresOf(item.dueKm(), language)));
    }

    /** @param text one of those about an appointment */
    String tellOf(MessageText text, Instant startsAt, String licensePlate, Shop shop) {
        Language language = shop.getLanguage();
        ZonedDateTime start = startsAt.atZone(shop.getTimeZone());
        return fill(
                text,
                language,
                Map.of(
                        "plate",
                        plainPlate(licensePlate),
                        "weekday",
                        DateTimeFormatter.ofPattern("EEEE", language.locale()).format(start),
                        "day",
                        dayOf(start.toLocalDate(), language),
                        "time",
                        DateTimeFormatter.ofPattern("HH:mm").format(start)));
    }

    /** The sentence is the subject too, so that it can be read without opening anything. */
    CustomerEmail asEmail(String sentence, String recipient, String link, Shop shop) {
        Language language = shop.getLanguage();
        ShopDetails details = shop.details();
        String shopName = PlainName.toStrangers(details.name(), LONGEST_SHOP);
        String subject = StringUtils.capitalize(sentence);
        String phone = details.phone() == null
                ? null
                : fill(MessageText.PHONE, language, Map.of("phone", plainPhone(details.phone())));
        String aboutTheShop = phone == null ? shopName : shopName + "\n" + phone;
        String why = fill(MessageText.WHY_EMAIL, language, Map.of("shop", shopName, "link", link));
        return new CustomerEmail(
                recipient,
                settings.from(),
                fill(MessageText.SENDER, language, Map.of("shop", shopName)),
                details.email(),
                subject,
                String.join("\n\n", subject, aboutTheShop, why) + "\n");
    }

    private static String plainPlate(String licensePlate) {
        return TOO_MANY_DIGITS.matcher(licensePlate).replaceFirst("$1");
    }

    /** People write numbers with dots and slashes, and 10.20.30.40 looks like an address. */
    private static String plainPhone(String phone) {
        return phone.replaceAll("[./]+", " ").strip();
    }

    private String fill(MessageText text, Language language, Map<String, String> values) {
        return Placeholders.fill(texts.in(language, text), values);
    }

    private static String dayOf(LocalDate day, Language language) {
        return DateTimeFormatter.ofPattern(language == Language.RO ? "dd.MM.yyyy" : "d MMM yyyy", language.locale())
                .format(day);
    }

    private static String kilometresOf(int kilometres, Language language) {
        return new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(language.locale())).format(kilometres);
    }
}
