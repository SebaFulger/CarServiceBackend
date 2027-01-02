package com.carservice.user;

import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.TenantScope;
import org.springframework.stereotype.Service;

/** For the person who was invited. They have no session, so the shop comes from the token in their link. */
@Service
class InvitationLinkService {

    private final InvitationService invitations;
    private final Passwords passwords;

    InvitationLinkService(InvitationService invitations, Passwords passwords) {
        this.invitations = invitations;
        this.passwords = passwords;
    }

    InvitationPreviewResponse lookUp(String linkToken) {
        ShopToken token = ShopToken.ofLink(linkToken);
        return TenantScope.inShop(token.shopId(), () -> invitations.lookUp(token));
    }

    void accept(AcceptInvitationRequest request) {
        ShopToken token = ShopToken.ofLink(request.token());
        TenantScope.inShop(token.shopId(), () -> {
            // Hashing is slow, and not done for a link that does not work.
            invitations.lookUp(token);
            String passwordHash = passwords.hashNew(request.password(), "password");
            invitations.accept(token, request.fullName(), passwordHash);
        });
    }
}
