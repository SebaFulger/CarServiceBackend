package com.carservice.auth;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.legal.TermsService;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The two halves of a registration, each of them all or nothing. */
@Component
class ShopRegistrar {

    private final Registrations registrations;
    private final EmailQueue emails;
    private final ShopRepository shops;
    private final UserRepository users;
    private final TermsService terms;
    private final AuditLog auditLog;

    ShopRegistrar(
            Registrations registrations,
            EmailQueue emails,
            ShopRepository shops,
            UserRepository users,
            TermsService terms,
            AuditLog auditLog) {
        this.registrations = registrations;
        this.emails = emails;
        this.shops = shops;
        this.users = users;
        this.terms = terms;
        this.auditLog = auditLog;
    }

    @Transactional
    void keep(Registration registration) {
        registrations.add(registration);
        emails.add(EmailKind.REGISTRATION, registration.email(), null, registration.id());
    }

    /** Creates the shop and its first owner. Of the registration only the address and the id are left to use. */
    @Transactional
    void create(String tokenHash, ConfirmRegistrationRequest chosen, String passwordHash) {
        Registration confirmed =
                registrations.take(tokenHash).orElseThrow(() -> new ApiException(ErrorCode.LINK_NOT_VALID));
        Shop shop = shops.save(new Shop(confirmed.id(), chosen.shopName(), chosen.language()));
        User owner = users.save(new User(confirmed.email(), chosen.fullName(), passwordHash, Role.OWNER));
        terms.noteForNewShop(owner.getId(), chosen.acceptedTerms());
        emails.forgetSentTo(confirmed.email());
        auditLog.recordChange(
                owner.getId(), AuditAction.CREATED, AuditSubject.SHOP, shop.getId(), null, shop.details());
        auditLog.recordChange(
                owner.getId(), AuditAction.CREATED, AuditSubject.USER, owner.getId(), null, owner.profile());
    }
}
