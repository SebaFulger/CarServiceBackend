package com.carservice.auth;

import com.carservice.tenancy.TenantScope;
import com.carservice.user.Passwords;
import java.util.UUID;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.springframework.stereotype.Service;

@Service
class RegistrationService {

    private final Passwords passwords;
    private final ShopRegistrar registrar;

    RegistrationService(Passwords passwords, ShopRegistrar registrar) {
        this.passwords = passwords;
        this.registrar = registrar;
    }

    /** The shop needs its id before it exists: the first owner is created inside its tenant scope. */
    RegistrationResponse register(RegisterRequest request) {
        String passwordHash = passwords.hashNew(request.password(), "password");
        UUID shopId = UuidVersion7Strategy.INSTANCE.generateUuid(null);
        return TenantScope.inShop(shopId, () -> registrar.create(shopId, request, passwordHash));
    }
}
