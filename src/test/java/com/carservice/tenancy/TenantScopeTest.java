package com.carservice.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class TenantScopeTest {

    private static final UUID NO_SHOP = new UUID(0, 0);
    private static final UUID NORTH = UUID.fromString("0193f0a1-0000-7000-8000-000000000001");
    private static final UUID SOUTH = UUID.fromString("0193f0a1-0000-7000-8000-000000000002");

    @AfterEach
    void forgetUserAndTransaction() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void matchesNoShopWithoutASessionOrAScope() {
        assertThat(TenantScope.current()).isEqualTo(NO_SHOP);
    }

    @Test
    void takesTheShopFromTheSignedInUser() {
        signInTo(NORTH);

        assertThat(TenantScope.current()).isEqualTo(NORTH);
    }

    @Test
    void returnsToTheOuterScopeWhenTheInnerOneEnds() {
        List<UUID> seen = TenantScope.inShop(NORTH, () -> {
            UUID inner = TenantScope.inShop(SOUTH, TenantScope::current);
            return List.of(inner, TenantScope.current());
        });

        assertThat(seen).containsExactly(SOUTH, NORTH);
        assertThat(TenantScope.current()).isEqualTo(NO_SHOP);
    }

    @Test
    void closesTheScopeWhenTheWorkFails() {
        Runnable failing = () -> {
            throw new UnsupportedOperationException();
        };

        assertThatThrownBy(() -> TenantScope.inShop(NORTH, failing)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(TenantScope.current()).isEqualTo(NO_SHOP);
    }

    @Test
    void onlyTheSystemScopeSeesEveryShop() {
        assertThat(TenantScope.isSystem(TenantScope.inSystem(TenantScope::current)))
                .isTrue();
        assertThat(TenantScope.isSystem(TenantScope.inShop(NORTH, TenantScope::current)))
                .isFalse();
        assertThat(TenantScope.isSystem(NO_SHOP)).isFalse();
    }

    @Test
    void refusesToChangeTheShopInsideATransaction() {
        signInTo(NORTH);
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertRefused(() -> TenantScope.inShop(SOUTH, TenantScope::current));
        assertRefused(() -> TenantScope.inSystem(TenantScope::current));
        assertThat(TenantScope.current()).isEqualTo(NORTH);
    }

    @Test
    void refusesToOpenAShopInATransactionThatStartedWithoutOne() {
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertRefused(() -> TenantScope.inShop(NORTH, TenantScope::current));
    }

    @Test
    void acceptsTheSameShopInsideATransaction() {
        signInTo(NORTH);
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThat(TenantScope.inShop(NORTH, TenantScope::current)).isEqualTo(NORTH);
    }

    private static void assertRefused(Supplier<UUID> scopeChange) {
        assertThatIllegalStateException().isThrownBy(scopeChange::get).withMessageContaining("before the transaction");
    }

    private static void signInTo(UUID shopId) {
        var user = new SignedInUser(UUID.randomUUID(), shopId, UUID.randomUUID(), Role.OWNER);
        SecurityContextHolder.getContext()
                .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }
}
