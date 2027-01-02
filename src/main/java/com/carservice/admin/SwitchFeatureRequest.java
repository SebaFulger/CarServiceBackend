package com.carservice.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** @param reason which only platform admins read */
record SwitchFeatureRequest(
        @NotNull Boolean enabled,
        @NotBlank @Size(min = 3, max = 500) String reason) {}
