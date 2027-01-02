package com.carservice.auth;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/** @param termsVersion what the owner has to accept with a tick, or null as long as the texts are a draft */
record RegistrationPreviewResponse(String email, @Nullable LocalDate termsVersion) {}
