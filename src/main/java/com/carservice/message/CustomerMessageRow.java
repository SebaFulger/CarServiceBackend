package com.carservice.message;

import com.carservice.user.User;
import com.carservice.vehicle.Vehicle;
import org.jspecify.annotations.Nullable;

/**
 * A message with all that it names, from one query.
 *
 * @param jobTemplate the name of the type of work, if it is about one that is still there
 */
record CustomerMessageRow(
        CustomerMessage message,
        @Nullable Vehicle vehicle,
        @Nullable String jobTemplate,
        @Nullable User caller) {}
