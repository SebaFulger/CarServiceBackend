package com.carservice.admin;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.security.RequestLimit;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Without a session there is nothing to do but to sign in, so whatever comes without one counts as that. */
class AdminRequestLimit extends RequestLimit {

    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final AdminProperties settings;

    AdminRequestLimit(AdminProperties settings, ApiErrorWriter errors, Clock clock) {
        super(errors, clock);
        this.settings = settings;
    }

    @Override
    protected Allowance allowanceFor(HttpServletRequest request) {
        Authentication signedIn = SecurityContextHolder.getContext().getAuthentication();
        if (signedIn != null && signedIn.getPrincipal() instanceof PlatformAdmin admin) {
            return new Allowance(admin.id(), settings.requestsPerMinute(), MINUTE);
        }
        return new Allowance(request.getRemoteAddr(), settings.signInsPerMinute(), MINUTE);
    }
}
