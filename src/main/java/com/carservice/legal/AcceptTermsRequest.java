package com.carservice.legal;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

record AcceptTermsRequest(@NotNull LocalDate version) {}
