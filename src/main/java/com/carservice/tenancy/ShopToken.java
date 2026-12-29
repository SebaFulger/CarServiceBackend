package com.carservice.tenancy;

import com.carservice.common.Sha256;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A secret as its holder has it, such as a refresh token or the token in a link: the shop id, so that the lookup can stay
 * inside that shop, and 256 random bits. The shop id proves nothing. Only a token whose hash is stored in that shop
 * counts.
 */
public final class ShopToken {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SHOP_BYTES = 16;
    private static final int RANDOM_BYTES = 32;

    private final String text;
    private final UUID shopId;

    private ShopToken(String text, UUID shopId) {
        this.text = text;
        this.shopId = shopId;
    }

    public static ShopToken generate(UUID shopId) {
        byte[] secret = new byte[RANDOM_BYTES];
        RANDOM.nextBytes(secret);
        byte[] token = ByteBuffer.allocate(SHOP_BYTES + RANDOM_BYTES)
                .putLong(shopId.getMostSignificantBits())
                .putLong(shopId.getLeastSignificantBits())
                .put(secret)
                .array();
        return new ShopToken(Base64.getUrlEncoder().withoutPadding().encodeToString(token), shopId);
    }

    /** Empty for anything that cannot be one of our tokens. */
    public static Optional<ShopToken> parse(@Nullable String text) {
        if (text == null) {
            return Optional.empty();
        }
        try {
            ByteBuffer token = ByteBuffer.wrap(Base64.getUrlDecoder().decode(text));
            return token.remaining() == SHOP_BYTES + RANDOM_BYTES
                    ? Optional.of(new ShopToken(text, new UUID(token.getLong(), token.getLong())))
                    : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * For a token from a link in an email.
     *
     * @throws ApiException with LINK_NOT_VALID for anything that cannot be one of our tokens
     */
    public static ShopToken ofLink(String text) {
        return parse(text).orElseThrow(() -> new ApiException(ErrorCode.LINK_NOT_VALID));
    }

    public String text() {
        return text;
    }

    public UUID shopId() {
        return shopId;
    }

    public String hash() {
        return Sha256.hex(text);
    }
}
