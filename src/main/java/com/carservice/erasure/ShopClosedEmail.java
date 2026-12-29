package com.carservice.erasure;

import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.PlainName;
import com.carservice.mail.QueuedEmail;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Tells an owner that the shop is closed, and until when it can be opened again. */
@Component
class ShopClosedEmail implements EmailAuthor {

    private final ShopRepository shops;

    ShopClosedEmail(ShopRepository shops) {
        this.shops = shops;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.SHOP_CLOSED;
    }

    /** Nothing once the shop is open again, because it would not be true. Only a platform admin can do that. */
    @Override
    public Optional<Email> write(QueuedEmail due) {
        return shops.findById(due.shopId())
                .flatMap(shop -> shop.getErasedAfter().map(erasedAfter -> write(shop, erasedAfter)));
    }

    private static Email write(Shop shop, Instant erasedAfter) {
        String day = DateTimeFormatter.ofPattern(
                        "d MMMM yyyy", shop.getLanguage().locale())
                .withZone(shop.getTimeZone())
                .format(erasedAfter);
        return new Email(
                EmailText.SHOP_CLOSED, shop.getLanguage(), Map.of("shop", PlainName.of(shop.getName()), "day", day));
    }
}
