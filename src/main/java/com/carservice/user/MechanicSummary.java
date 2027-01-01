package com.carservice.user;

import java.util.UUID;

/** A colleague as work and appointments name them, also after they have left. */
public record MechanicSummary(UUID id, String fullName) {

    public static MechanicSummary from(User mechanic) {
        return new MechanicSummary(mechanic.getId(), mechanic.getFullName());
    }
}
