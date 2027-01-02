package com.carservice.push;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * @param token from APNs on iOS and from FCM on Android. In other letters 1,024 of them would not fit into the unique index
 */
record PushDeviceRequest(
        @NotNull PushPlatform platform,

        @NotBlank @Size(max = 1024) @Pattern(regexp = "^[\\x21-\\x7E]+$")
        String token) {

    /** Without the token, which says to a service where a phone is. */
    @Override
    public String toString() {
        return "PushDeviceRequest[platform=" + platform + "]";
    }
}
