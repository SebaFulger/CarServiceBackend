package com.carservice.admin;

import java.time.Instant;

record AdminSessionResponse(String token, Instant expiresAt) {}
