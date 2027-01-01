package com.carservice.message;

import java.time.Instant;
import java.time.ZoneId;

/** Messages of all shops of one time zone that could leave, or were refused once. Names no shop. */
record WaitingSince(ZoneId zone, MessageKind kind, Instant oldest) {}
