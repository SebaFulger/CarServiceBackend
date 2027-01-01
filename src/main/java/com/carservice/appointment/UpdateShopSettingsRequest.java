package com.carservice.appointment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

record UpdateShopSettingsRequest(
        @NotNull @Size(max = 7) List<@NotNull @Valid OpeningHours> openingHours,
        @NotNull @Size(max = 5) List<@NotNull NoticeKind> notices,
        @NotNull Integer version) {}
