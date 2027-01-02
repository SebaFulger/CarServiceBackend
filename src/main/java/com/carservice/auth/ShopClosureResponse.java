package com.carservice.auth;

import java.time.Instant;

/** @param erasedAfter until then a platform admin can open the shop again */
record ShopClosureResponse(Instant erasedAfter) {}
