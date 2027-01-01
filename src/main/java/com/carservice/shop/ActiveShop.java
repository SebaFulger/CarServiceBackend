package com.carservice.shop;

import java.time.ZoneId;
import java.util.UUID;

/** One that is open for business, with the clock that counts there. */
public record ActiveShop(UUID id, ZoneId timeZone) {}
