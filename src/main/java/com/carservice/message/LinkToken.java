package com.carservice.message;

import com.carservice.common.Sha256;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The secret in the link that stops all messages. Shorter than the others of ours, and without the shop, because an SMS has
 * little room and all it can do is stop messages (ADR 0024).
 */
final class LinkToken {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int BYTES = 16;

    private LinkToken() {}

    static String next() {
        byte[] secret = new byte[BYTES];
        RANDOM.nextBytes(secret);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    }

    /** All that the database knows of it. */
    static String hash(String token) {
        return Sha256.hex(token);
    }
}
