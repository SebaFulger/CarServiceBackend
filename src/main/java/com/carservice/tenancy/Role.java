package com.carservice.tenancy;

/** What someone may do in their shop. The access rules per endpoint are in docs/architecture.md. */
public enum Role {
    OWNER,
    MECHANIC,
    READ_ONLY
}
