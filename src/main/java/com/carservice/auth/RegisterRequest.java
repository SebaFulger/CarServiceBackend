package com.carservice.auth;

import com.carservice.common.Language;
import com.carservice.common.web.InputText;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Only the address. Anyone can name any, so what else they type must not reach the person who reads its mail. */
record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull Language language) {

    RegisterRequest {
        email = InputText.lowercase(email);
    }
}
