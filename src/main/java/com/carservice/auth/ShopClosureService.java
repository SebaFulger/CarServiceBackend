package com.carservice.auth;

import com.carservice.erasure.ShopClosingService;
import com.carservice.tenancy.SignedInUser;
import org.springframework.stereotype.Service;

/** Asks for the password before a shop is closed. That is slow, so it happens before the transaction. */
@Service
class ShopClosureService {

    private static final String PASSWORD = "currentPassword";

    private final CurrentPassword currentPassword;
    private final ShopClosingService closing;

    ShopClosureService(CurrentPassword currentPassword, ShopClosingService closing) {
        this.currentPassword = currentPassword;
        this.closing = closing;
    }

    ShopClosureResponse close(SignedInUser me, CloseShopRequest request) {
        String provenHash = currentPassword.prove(me.userId(), request.currentPassword(), PASSWORD);
        return closing.close(me, provenHash)
                .map(ShopClosureResponse::new)
                .orElseThrow(() -> CurrentPassword.wrong(PASSWORD));
    }
}
