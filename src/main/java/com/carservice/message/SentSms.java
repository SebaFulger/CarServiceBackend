package com.carservice.message;

import java.time.Instant;

/** An SMS that may be billed, and when it was handed over. Names no shop. */
record SentSms(Instant at, int parts) {}
