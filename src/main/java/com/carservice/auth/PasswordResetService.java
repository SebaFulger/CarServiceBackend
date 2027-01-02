package com.carservice.auth;

import com.carservice.common.security.LoginThrottle;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.Passwords;
import org.springframework.stereotype.Service;

@Service
class PasswordResetService {

    private final EmailQueue emails;
    private final AccountLinkService links;
    private final Passwords passwords;
    private final LoginThrottle throttle;

    PasswordResetService(EmailQueue emails, AccountLinkService links, Passwords passwords, LoginThrottle throttle) {
        this.emails = emails;
        this.links = links;
        this.passwords = passwords;
        this.throttle = throttle;
    }

    /** Does the same work for every address. Whether it has an account is only looked up when the email is sent. */
    void request(PasswordResetRequest request) {
        emails.add(EmailKind.PASSWORD_RESET, request.email(), null, null);
    }

    void reset(ResetPasswordRequest request) {
        ShopToken token = ShopToken.ofLink(request.token());
        TenantScope.inShop(token.shopId(), () -> {
            links.requireReset(token.hash());
            String newHash = passwords.hashNew(request.newPassword(), "newPassword");
            // Whoever locked the account with wrong guesses has nothing left to guess.
            throttle.clear(links.resetPassword(token.hash(), newHash));
        });
    }
}
