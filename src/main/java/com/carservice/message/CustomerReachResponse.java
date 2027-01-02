package com.carservice.message;

import com.carservice.appointment.MessageBarrier;
import com.carservice.customer.ContactChannel;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * @param channel the one that the next message is expected to take, or null if there is a barrier
 * @param addressStoppedAt when somebody else with the same email or phone said no, or null
 */
record CustomerReachResponse(
        @Nullable ContactChannel channel,
        @Nullable MessageBarrier barrier,
        @Nullable Instant addressStoppedAt) {}
