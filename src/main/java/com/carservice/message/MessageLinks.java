package com.carservice.message;

import com.carservice.common.Turns;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.TenantScope;
import java.time.Duration;
import org.springframework.stereotype.Service;

/**
 * What a customer can do with the link in a message. The token names no shop, so finding whom it went to looks into all of
 * them. The rest happens in the scope of that shop, also if it is suspended or closed: whoever has had enough can say so.
 */
@Service
class MessageLinks {

    private static final int STOPS_AT_ONCE = 3;
    private static final int STOPS_PER_SHOP = 1;
    private static final Duration TURN_TIMEOUT = Duration.ofSeconds(5);

    private final CustomerMessageRepository links;
    private final CustomerMessageService messages;
    private final Turns turns = new Turns(STOPS_AT_ONCE, STOPS_PER_SHOP, TURN_TIMEOUT);

    MessageLinks(CustomerMessageRepository links, CustomerMessageService messages) {
        this.links = links;
        this.messages = messages;
    }

    /** Changes nothing, because programs that scan emails open links too. */
    MessageLinkResponse lookUp(String token) {
        LinkOwner owner = find(token);
        return TenantScope.inShop(owner.shopId(), () -> messages.describe(owner));
    }

    /**
     * Stops of one shop wait for each other at the lock on its settings. They take turns before that, where whoever waits holds
     * no connection to the database, or many at once would leave none for the other shops.
     *
     * @throws ApiException also with RATE_LIMITED if the one before takes too long
     */
    void stop(String token) {
        LinkOwner owner = find(token);
        try (var turn = turns.take(owner.shopId())) {
            TenantScope.inShop(owner.shopId(), () -> {
                while (messages.stopSome(owner)) {
                    // Each time some more of those with the same address, until nobody is left.
                }
            });
        }
    }

    /** Whatever is wrong with a token, the answer is the same. */
    private LinkOwner find(String token) {
        return TenantScope.inSystem(() -> links.findByLinkHash(LinkToken.hash(token)))
                .orElseThrow(() -> new ApiException(ErrorCode.LINK_NOT_VALID));
    }
}
