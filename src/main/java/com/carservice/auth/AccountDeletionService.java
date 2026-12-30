package com.carservice.auth;

import com.carservice.erasure.AccountErasingService;
import com.carservice.tenancy.SignedInUser;
import org.springframework.stereotype.Service;

/** Asks for the password before an account is erased. That is slow, so it happens before the transaction. */
@Service
class AccountDeletionService {

    private static final String PASSWORD = "currentPassword";

    private final CurrentPassword currentPassword;
    private final AccountErasingService erasing;

    AccountDeletionService(CurrentPassword currentPassword, AccountErasingService erasing) {
        this.currentPassword = currentPassword;
        this.erasing = erasing;
    }

    void deleteOwn(SignedInUser me, DeleteOwnAccountRequest request) {
        String provenHash = currentPassword.prove(me.userId(), request.currentPassword(), PASSWORD);
        if (!erasing.eraseOwn(me, provenHash)) {
            throw CurrentPassword.wrong(PASSWORD);
        }
    }
}
