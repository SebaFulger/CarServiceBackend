package com.carservice.erasure;

import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.PlainName;
import com.carservice.mail.QueuedEmail;
import com.carservice.shop.ShopRepository;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Tells an owner that a customer was erased. Not whom, because an email stays where nobody can erase it. */
@Component
class CustomerErasedEmail implements EmailAuthor {

    private final ShopRepository shops;

    CustomerErasedEmail(ShopRepository shops) {
        this.shops = shops;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.CUSTOMER_ERASED;
    }

    /** Whatever the state of the shop by now: the customer is gone. */
    @Override
    public Optional<Email> write(QueuedEmail due) {
        return shops.findById(due.shopId())
                .map(shop -> new Email(
                        EmailText.CUSTOMER_ERASED, shop.getLanguage(), Map.of("shop", PlainName.of(shop.getName()))));
    }
}
