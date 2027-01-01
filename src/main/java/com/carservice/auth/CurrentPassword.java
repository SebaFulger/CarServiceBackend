package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.security.LoginThrottle;
import com.carservice.user.Passwords;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Asks someone for the password of their account again. Wrong ones count towards the same lock as sign-in. */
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
     * @param field the name of the password in the request, for the answer if it is wrong
     * @return the hash it was checked against. The change that follows has to compare it again, under a lock.
     */
    String prove(UUID userId, String typed, String field) {
        return prove(users.find(userId).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED)), typed, field);
    }

    /** The same for someone who is not signed in. */
    String prove(User user, String typed, String field) {
        throttle.countAttempt(user.getEmail());
        if (!passwords.matches(typed, user.getPasswordHash())) {
            throw wrong(field);
        }
        throttle.clear(user.getEmail());
        return user.getPasswordHash();
    }

    static ApiException wrong(String field) {
        return ApiException.invalidField(field, FieldErrorCode.INCORRECT_PASSWORD);
    }
}
