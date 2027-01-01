package com.carservice.document;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record OpenShareLinkRequest(@NotBlank @Size(max = 200) String token) {}
