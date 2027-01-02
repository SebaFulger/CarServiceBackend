package com.carservice.auth;

import com.carservice.common.Language;
import com.carservice.common.web.AsTyped;
import com.carservice.user.FitsBcrypt;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/** @param acceptedTerms the version that the owner has ticked, or null */
record ConfirmRegistrationRequest(
        @NotBlank @Size(max = 200) String token,
        @NotBlank @Size(max = 120) String shopName,
        @NotBlank @Size(max = 120) String fullName,

        @NotBlank @Size(min = 12, max = 72) @FitsBcrypt @AsTyped
        String password,

        @NotNull Language language,
        @Nullable LocalDate acceptedTerms) {}
