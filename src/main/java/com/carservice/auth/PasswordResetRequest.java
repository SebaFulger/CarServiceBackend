package com.carservice.auth;

import com.carservice.common.web.InputText;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record PasswordResetRequest(
        @NotBlank @Email @Size(max = 254) String email) {

    PasswordResetRequest {
        email = InputText.lowercase(email);
    }
}
