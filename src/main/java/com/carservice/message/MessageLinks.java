package com.carservice.message;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.TenantScope;
import org.springframework.stereotype.Service;

/**
 * What a customer can do with the link in a message. The token names no shop, so finding whom it went to looks into all of
 * them. The rest happens in the scope of that shop, also if it is suspended or closed: whoever has had enough can say so.
 */
@Service
class MessageLinks {

    private final CustomerMessageRepository links;
    private final CustomerMessageService messages;

    MessageLinks(CustomerMessageRepository links, CustomerMessageService messages) {
        this.links = links;
        this.messages = messages;
    }

    /** Changes nothing, because programs that scan emails open links too. */
    MessageLinkResponse lookUp(String token) {
        LinkOwner owner = find(token);
        return TenantScope.inShop(owner.shopId(), () -> messages.describe(owner));
    }

    void stop(String token) {
        LinkOwner owner = find(token);
        TenantScope.inShop(owner.shopId(), () -> {
            while (messages.stopSome(owner)) {
                // Each time some more of those with the same address, until nobody is left.
            }
        });
    }

    /** Whatever is wrong with a token, the answer is the same. */
    private LinkOwner find(String token) {
        return TenantScope.inSystem(() -> links.findByLinkHash(LinkToken.hash(token)))
                .orElseThrow(() -> new ApiException(ErrorCode.LINK_NOT_VALID));
    }
}
