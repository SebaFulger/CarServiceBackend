package com.carservice.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record LookUpInvitationRequest(@NotBlank @Size(max = 200) String token) {}
