package com.carservice.erasure;

import com.carservice.erasure.Erasures.ReturnedCustomer;
import com.carservice.erasure.Erasures.ReturnedUser;
import com.carservice.tenancy.TenantScope;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Erases every night the shops that were closed 30 days ago, and whatever a restore of an older backup has brought back.
 * Each is a transaction of its own: another instance waits only for that one and then finds nothing, and one that fails
 * does not hold up the rest.
 */
@Component
class ErasureJob {

    private static final Logger log = LoggerFactory.getLogger(ErasureJob.class);

    private final Erasures erasures;
    private final CustomerErasingService customers;
    private final AccountErasingService accounts;

    ErasureJob(Erasures erasures, CustomerErasingService customers, AccountErasingService accounts) {
        this.erasures = erasures;
        this.customers = customers;
        this.accounts = accounts;
    }

    @Scheduled(cron = "${app.erasure.cron}")
    void eraseDue() {
        for (UUID shop : erasures.findShopsToPurge()) {
            attempt("shop", shop, () -> erasures.purgeShop(shop));
        }
        for (ReturnedCustomer customer : erasures.findReturnedCustomers()) {
            attempt(
                    "customer",
                    customer.id(),
                    () -> TenantScope.inShop(
                            customer.shopId(), () -> customers.eraseAgain(customer.shopId(), customer.id())));
        }
        for (ReturnedUser user : erasures.findReturnedUsers()) {
            attempt(
                    "account",
                    user.id(),
                    () -> TenantScope.inShop(user.shopId(), () -> accounts.eraseAgain(user.shopId(), user.id())));
        }
    }

    private static void attempt(String kind, UUID id, BooleanSupplier erasure) {
        try {
            if (erasure.getAsBoolean()) {
                log.info("Erased {} {}", kind, id);
            }
        } catch (RuntimeException e) {
            log.error("Could not erase {} {}, trying again tomorrow", kind, id, e);
        }
    }
}
