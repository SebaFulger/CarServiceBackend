package com.carservice.user;

import com.carservice.common.web.AsTyped;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record AcceptInvitationRequest(
        @NotBlank @Size(max = 200) String token,
        @NotBlank @Size(max = 120) String fullName,

        @NotBlank @Size(min = 12, max = 72) @FitsBcrypt @AsTyped
        String password) {}
