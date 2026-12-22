package com.carservice.auth;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The refresh token as the client holds it: the shop id, so that the lookup can stay inside that shop, and 256 random
 * bits. The shop id proves nothing. Only a token whose hash is stored in that shop counts.
 */
final class RefreshTokenValue {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SHOP_BYTES = 16;
    private static final int RANDOM_BYTES = 32;

    private final String text;
    private final UUID shopId;

    private RefreshTokenValue(String text, UUID shopId) {
        this.text = text;
        this.shopId = shopId;
    }

    static RefreshTokenValue generate(UUID shopId) {
        byte[] secret = new byte[RANDOM_BYTES];
        RANDOM.nextBytes(secret);
        byte[] token = ByteBuffer.allocate(SHOP_BYTES + RANDOM_BYTES)
                .putLong(shopId.getMostSignificantBits())
                .putLong(shopId.getLeastSignificantBits())
                .put(secret)
                .array();
        return new RefreshTokenValue(Base64.getUrlEncoder().withoutPadding().encodeToString(token), shopId);
    }

    /** Empty for anything that cannot be one of our tokens. */
    static Optional<RefreshTokenValue> parse(@Nullable String text) {
        if (text == null) {
            return Optional.empty();
        }
        try {
            ByteBuffer token = ByteBuffer.wrap(Base64.getUrlDecoder().decode(text));
            return token.remaining() == SHOP_BYTES + RANDOM_BYTES
                    ? Optional.of(new RefreshTokenValue(text, new UUID(token.getLong(), token.getLong())))
                    : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    String text() {
        return text;
    }

    UUID shopId() {
        return shopId;
    }

    String hash() {
        return Sha256.hex(text);
    }
}
