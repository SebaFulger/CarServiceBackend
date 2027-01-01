package com.carservice.user;

import com.carservice.tenancy.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record UpdateUserRequest(
        @NotBlank @Size(max = 120) String fullName,
        @NotNull Role role,
        @NotNull Boolean active,
        @NotNull Integer version) {}
