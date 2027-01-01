package com.carservice.tenancy;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The shop whose data the current thread works with. A signed-in request needs nothing: its shop comes from the
 * session. Sign-in, registration, refresh and jobs have no session yet and open a scope around their work.
 *
 * <p>Open the scope first and the transaction inside it. Hibernate keeps the shop that its session started with, so a
 * later change would be ignored without a word. That is why it throws here.
 */
public final class TenantScope {

    /** Matches no shop. Reads come back empty and inserts break a foreign key. */
    private static final UUID NO_SHOP = new UUID(0, 0);

    /** Stands for all shops. Random at each start, so that no id from outside can equal it. */
    private static final UUID SYSTEM = UUID.randomUUID();

    private static final ThreadLocal<UUID> OPENED = new ThreadLocal<>();

    private TenantScope() {}

    public static <T> T inShop(UUID shopId, Supplier<T> work) {
        return within(shopId, work);
    }

    public static void inShop(UUID shopId, Runnable work) {
        within(shopId, () -> {
            work.run();
            return null;
        });
    }

    /** Sees every shop. Only for the classes that ArchitectureTest lists, and for a single narrow query. */
    public static <T> T inSystem(Supplier<T> work) {
        return within(SYSTEM, work);
    }

    static UUID current() {
        UUID opened = OPENED.get();
        return opened != null
                ? opened
                : SignedInUser.current().map(SignedInUser::shopId).orElse(NO_SHOP);
    }

    static boolean isSystem(UUID tenant) {
        return SYSTEM.equals(tenant);
    }

    private static <T> T within(UUID tenant, Supplier<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive() && !tenant.equals(current())) {
            throw new IllegalStateException("The tenant scope has to be opened before the transaction");
        }
        UUID outer = OPENED.get();
        OPENED.set(tenant);
        try {
            return work.get();
        } finally {
            if (outer == null) {
                OPENED.remove();
            } else {
                OPENED.set(outer);
            }
        }
    }
}
