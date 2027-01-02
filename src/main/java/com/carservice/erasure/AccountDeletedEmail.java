package com.carservice.erasure;

import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.PlainName;
import com.carservice.mail.QueuedEmail;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Tells an owner that someone has deleted their account. Not who, because an email stays where nobody can erase it. */
@Component
class AccountDeletedEmail implements EmailAuthor {

    private final ShopRepository shops;

    AccountDeletedEmail(ShopRepository shops) {
        this.shops = shops;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.ACCOUNT_DELETED;
    }

    /** Whatever the state of the shop by now: the account is gone. */
    @Override
    public Optional<Email> write(QueuedEmail due) {
        return shops.findById(due.shopId()).map(shop -> write(due, shop));
    }

    private static Email write(QueuedEmail due, Shop shop) {
        String day = DateTimeFormatter.ofPattern(
                        "d MMMM yyyy", shop.getLanguage().locale())
                .withZone(shop.getTimeZone())
                .format(due.createdAt());
        return new Email(
                EmailText.ACCOUNT_DELETED,
                shop.getLanguage(),
                Map.of("shop", PlainName.of(shop.getName()), "day", day));
    }
}
