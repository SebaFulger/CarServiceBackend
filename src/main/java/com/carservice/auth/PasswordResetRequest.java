package com.carservice.auth;

import com.carservice.common.ValidEmail;
import com.carservice.common.web.InputText;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record PasswordResetRequest(
        @NotBlank @ValidEmail @Size(max = ValidEmail.MAX_LENGTH)
        String email) {

    PasswordResetRequest {
        email = InputText.lowercase(email);
    }
}
