package com.carservice.auth;

import com.carservice.common.web.AsTyped;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record DeleteOwnAccountRequest(
        @NotBlank @Size(max = 200) @AsTyped String currentPassword) {}
