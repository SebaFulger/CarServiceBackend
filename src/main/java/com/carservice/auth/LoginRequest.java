package com.carservice.auth;

import com.carservice.common.web.AsTyped;
import com.carservice.common.web.InputText;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record LoginRequest(
        @NotBlank @Size(max = 254) String email,
        @NotBlank @Size(max = 200) @AsTyped String password) {

    LoginRequest {
        email = InputText.lowercase(email);
    }
}
