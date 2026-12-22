package com.carservice.tenancy;

import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;

/** Who is asking, as the database knows them at the moment of this request. The principal of a signed-in request. */
public record SignedInUser(UUID userId, UUID shopId, UUID sessionId, Role role) {

    public static Optional<SignedInUser> current() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .map(authentication -> authentication.getPrincipal() instanceof SignedInUser user ? user : null);
    }
}
