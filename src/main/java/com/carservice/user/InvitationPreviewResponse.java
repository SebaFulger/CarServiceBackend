package com.carservice.user;

import com.carservice.tenancy.Role;

record InvitationPreviewResponse(String shopName, String email, Role role) {}
