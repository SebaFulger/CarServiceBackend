package com.carservice.user;

import com.carservice.common.ValidEmail;
import com.carservice.common.web.InputText;
import com.carservice.tenancy.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record InviteUserRequest(
        @NotBlank @ValidEmail @Size(max = ValidEmail.MAX_LENGTH)
        String email,

        @NotNull Role role) {

    InviteUserRequest {
        email = InputText.lowercase(email);
    }
}
