package com.carservice.admin;

import com.carservice.common.web.AsTyped;
import com.carservice.common.web.InputText;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record AdminSignInRequest(
        @NotBlank @Size(max = 254) String email,
        @NotBlank @Size(max = 200) @AsTyped String password) {

    AdminSignInRequest {
        email = InputText.lowercase(email);
    }
}
