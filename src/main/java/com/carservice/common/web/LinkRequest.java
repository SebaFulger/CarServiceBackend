package com.carservice.common.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The token of a link that we have sent. It comes in a body, because addresses end up in logs. */
public record LinkRequest(@NotBlank @Size(max = 200) String token) {}
