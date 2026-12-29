package com.carservice.common;

import java.util.UUID;
import org.hibernate.id.uuid.UuidVersion7Strategy;

/** For rows that Hibernate does not write, or that need their id before they exist. */
public final class Ids {

    private Ids() {}

    public static UUID next() {
        return UuidVersion7Strategy.INSTANCE.generateUuid(null);
    }
}
