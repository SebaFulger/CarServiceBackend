package com.carservice.support;

/** One signed-in person per role, all in the same shop. */
public record Team(Session owner, Session mechanic, Session readOnly) {

    public Session withRole(String role) {
        return switch (role) {
            case "OWNER" -> owner;
            case "MECHANIC" -> mechanic;
            case "READ_ONLY" -> readOnly;
            default -> throw new IllegalArgumentException(role);
        };
    }
}
