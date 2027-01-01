package com.carservice.user;

import com.carservice.tenancy.Role;
import java.time.Instant;
import java.util.UUID;

record UserResponse(
        UUID id,
        String fullName,
        String email,
        Role role,
        boolean active,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                user.isActive(),
                user.getCreatedAt(),
                user.getUpdatedAt(),
                user.getVersion());
    }
}
