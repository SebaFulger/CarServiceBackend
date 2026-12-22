package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.Passwords;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import org.springframework.stereotype.Service;

/** Asks for the current password, and counts wrong ones towards the same lock as sign-in. */
@Service
class PasswordChangeService {

    private final UserRepository users;
    private final LoginThrottle throttle;
    private final Passwords passwords;
    private final SessionService sessions;

    PasswordChangeService(UserRepository users, LoginThrottle throttle, Passwords passwords, SessionService sessions) {
        this.users = users;
        this.throttle = throttle;
        this.passwords = passwords;
        this.sessions = sessions;
    }

    void change(SignedInUser me, ChangePasswordRequest request) {
        User user = users.find(me.userId()).orElseThrow();
        throttle.countAttempt(user.getEmail());
        if (!passwords.matches(request.currentPassword(), user.getPasswordHash())) {
            throw wrongCurrentPassword();
        }
        throttle.clear(user.getEmail());
        String newHash = passwords.hashNew(request.newPassword(), "newPassword");
        if (!sessions.replacePassword(me, user.getPasswordHash(), newHash)) {
            throw wrongCurrentPassword();
        }
    }

    private static ApiException wrongCurrentPassword() {
        return ApiException.invalidField("currentPassword", FieldErrorCode.INCORRECT_PASSWORD);
    }
}
