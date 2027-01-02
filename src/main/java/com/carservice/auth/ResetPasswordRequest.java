package com.carservice.auth;

import com.carservice.common.web.AsTyped;
import com.carservice.user.FitsBcrypt;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record ResetPasswordRequest(
        @NotBlank @Size(max = 200) String token,

        @NotBlank @Size(min = 12, max = 72) @FitsBcrypt @AsTyped
        String newPassword) {}
