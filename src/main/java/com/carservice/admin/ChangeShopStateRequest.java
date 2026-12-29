package com.carservice.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** @param reason for the owners, who see it in their log */
record ChangeShopStateRequest(
        @NotBlank @Size(min = 3, max = 500) String reason,
        @NotNull Integer version) {}
