package com.carservice.user;

import com.carservice.common.web.AsTyped;
import com.carservice.common.web.InputText;
import com.carservice.tenancy.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record CreateUserRequest(
        @NotBlank @Size(max = 120) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull Role role,

        @NotBlank @Size(min = 12, max = 72) @FitsBcrypt @AsTyped
        String password) {

    CreateUserRequest {
        email = InputText.lowercase(email);
    }
}
