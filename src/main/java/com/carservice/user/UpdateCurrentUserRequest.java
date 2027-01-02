package com.carservice.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record UpdateCurrentUserRequest(
        @NotBlank @Size(max = 120) String fullName, @NotNull Integer version) {}
