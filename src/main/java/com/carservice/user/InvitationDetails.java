package com.carservice.user;

import com.carservice.tenancy.Role;

/** What an owner decides about an invitation, as the audit log has it. */
record InvitationDetails(String email, Role role) {}
