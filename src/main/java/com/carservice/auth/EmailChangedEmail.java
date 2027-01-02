package com.carservice.auth;

import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.QueuedEmail;
import com.carservice.shop.ShopRepository;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Tells the old address, in case it was not its owner who changed it. */
@Component
class EmailChangedEmail implements EmailAuthor {

    private final ShopRepository shops;

    EmailChangedEmail(ShopRepository shops) {
        this.shops = shops;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.EMAIL_CHANGED;
    }

    @Override
    public Optional<Email> write(QueuedEmail due) {
        return shops.findById(due.shopId())
                .map(shop -> new Email(EmailText.EMAIL_CHANGED, shop.getLanguage(), Map.of()));
    }
}
