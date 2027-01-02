package com.carservice.requestkey;

import static org.mockito.Mockito.mock;

import java.time.Clock;

/** For unit tests of services whose requests come without a key. RequestKeyIT sends some with one. */
public final class WithoutKeys {

    private WithoutKeys() {}

    public static RequestKeys requestKeys() {
        return new RequestKeys(mock(), new RequestKeyProperties(1), Clock.systemUTC());
    }
}
