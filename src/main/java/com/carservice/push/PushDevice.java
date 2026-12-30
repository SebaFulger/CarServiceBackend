package com.carservice.push;

import java.util.UUID;

/** A phone, and the session that it is signed in with. */
record PushDevice(UUID sessionId, PushPlatform platform, String token) {}
