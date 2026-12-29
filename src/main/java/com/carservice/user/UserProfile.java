package com.carservice.user;

import com.carservice.tenancy.Role;

/** What there is to change about a colleague, as the audit log compares it. */
public record UserProfile(String fullName, String email, Role role, boolean active) {}
