package com.carservice.auth;

import com.carservice.common.Language;
import com.carservice.common.web.AsTyped;
import com.carservice.common.web.InputText;
import com.carservice.user.FitsBcrypt;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record RegisterRequest(
        @NotBlank @Size(max = 120) String shopName,
        @NotBlank @Size(max = 120) String fullName,
        @NotBlank @Email @Size(max = 254) String email,

        @NotBlank @Size(min = 12, max = 72) @FitsBcrypt @AsTyped
        String password,

        @NotNull Language language) {

    RegisterRequest {
        email = InputText.lowercase(email);
    }
}
