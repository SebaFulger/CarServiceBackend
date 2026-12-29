package com.carservice.user;

import com.carservice.common.web.InputText;
import com.carservice.tenancy.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record InviteUserRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull Role role) {

    InviteUserRequest {
        email = InputText.lowercase(email);
    }
}
