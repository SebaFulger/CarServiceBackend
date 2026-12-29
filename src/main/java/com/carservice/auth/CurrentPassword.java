package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.Passwords;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import org.springframework.stereotype.Component;

/** Asks someone who is signed in for their password again. Wrong ones count towards the same lock as sign-in. */
@Component
class CurrentPassword {

    private final UserRepository users;
    private final LoginThrottle throttle;
    private final Passwords passwords;

    CurrentPassword(UserRepository users, LoginThrottle throttle, Passwords passwords) {
        this.users = users;
        this.throttle = throttle;
        this.passwords = passwords;
    }

    /**
     * Slow, so call it outside a transaction.
     *
     * @return the hash it was checked against. The change that follows has to compare it again, under a lock.
     */
    String prove(SignedInUser me, String typed) {
        User user = users.find(me.userId()).orElseThrow();
        throttle.countAttempt(user.getEmail());
        if (!passwords.matches(typed, user.getPasswordHash())) {
            throw wrong();
        }
        throttle.clear(user.getEmail());
        return user.getPasswordHash();
    }

    static ApiException wrong() {
        return ApiException.invalidField("currentPassword", FieldErrorCode.INCORRECT_PASSWORD);
    }
}
