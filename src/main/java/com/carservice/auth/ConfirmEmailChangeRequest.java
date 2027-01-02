package com.carservice.auth;

import com.carservice.common.web.AsTyped;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param password of the account whose email changes */
record ConfirmEmailChangeRequest(
        @NotBlank @Size(max = 200) String token,
        @NotBlank @Size(max = 200) @AsTyped String password) {}
