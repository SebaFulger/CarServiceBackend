package com.carservice.auth;

import com.carservice.tenancy.SignedInUser;
import com.carservice.user.Passwords;
import org.springframework.stereotype.Service;

@Service
class PasswordChangeService {

    private final CurrentPassword currentPassword;
    private final Passwords passwords;
    private final SessionService sessions;

    PasswordChangeService(CurrentPassword currentPassword, Passwords passwords, SessionService sessions) {
        this.currentPassword = currentPassword;
        this.passwords = passwords;
        this.sessions = sessions;
    }

    void change(SignedInUser me, ChangePasswordRequest request) {
        String provenHash = currentPassword.prove(me, request.currentPassword());
        String newHash = passwords.hashNew(request.newPassword(), "newPassword");
        if (!sessions.replacePassword(me, provenHash, newHash)) {
            throw CurrentPassword.wrong();
        }
    }
}
