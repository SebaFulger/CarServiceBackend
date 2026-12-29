package com.carservice.auth;

import com.carservice.common.web.AsTyped;
import com.carservice.common.web.InputText;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record ChangeEmailRequest(
        @NotBlank @Email @Size(max = 254) String newEmail,
        @NotBlank @Size(max = 200) @AsTyped String currentPassword) {

    ChangeEmailRequest {
        newEmail = InputText.lowercase(newEmail);
    }
}
