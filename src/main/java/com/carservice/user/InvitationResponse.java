package com.carservice.user;

import com.carservice.tenancy.Role;
import java.time.Instant;
import java.util.UUID;

record InvitationResponse(UUID id, String email, Role role, Instant createdAt, Instant expiresAt) {

    static InvitationResponse from(Invitation invitation) {
        return new InvitationResponse(
                invitation.getId(),
                invitation.getEmail(),
                invitation.getRole(),
                invitation.getCreatedAt(),
                invitation.getExpiresAt());
    }
}
