package com.carservice.auth;

import com.carservice.common.web.AsTyped;
import com.carservice.user.FitsBcrypt;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record ChangePasswordRequest(
        @NotBlank @Size(max = 200) @AsTyped String currentPassword,

        @NotBlank @Size(min = 12, max = 72) @FitsBcrypt @AsTyped
        String newPassword) {}
