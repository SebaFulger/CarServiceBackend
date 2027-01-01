package com.carservice.admin;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.security.LoginThrottle;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** The same rules as for the people of a shop: no answer and no time tells whether an email has an account. */
@Service
class AdminSignInService {

    /** In front of the email, so that these attempts count apart from those at the sign-in of the shops. */
    private static final String THROTTLED = "platform admin ";

    /** BCrypt ignores the rest, so it would accept anything after the right beginning. */
    private static final int LONGEST_PASSWORD_BYTES = 72;

    private final AdminAccounts accounts;
    private final LoginThrottle throttle;
    private final PasswordEncoder passwords;
    private final String hashOfNobody;

    AdminSignInService(AdminAccounts accounts, LoginThrottle throttle, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.throttle = throttle;
        this.passwords = passwords;
        this.hashOfNobody = passwords.encode(UUID.randomUUID().toString());
    }

    AdminSessionResponse signIn(AdminSignInRequest request) {
        String counter = THROTTLED + request.email();
        throttle.countAttempt(counter);
        accounts.deleteExpiredSessions();
        var account = accounts.find(request.email());
        boolean matches = passwords.matches(
                request.password(),
                account.map(AdminAccounts.Account::passwordHash).orElse(hashOfNobody));
        AdminSessionResponse session = account.filter(found -> matches && fits(request.password()))
                .flatMap(accounts::startSession)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS));
        throttle.clear(counter);
        return session;
    }

    void signOut(PlatformAdmin me) {
        accounts.endSession(me);
    }

    private static boolean fits(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= LONGEST_PASSWORD_BYTES;
    }
}
