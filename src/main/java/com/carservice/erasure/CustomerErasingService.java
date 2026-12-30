package com.carservice.erasure;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.CustomerRepository;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.UserRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases customers. Each is locked first, so that of two who ask at once the second finds nobody, and logs nothing. The
 * lock is the one that the database takes too: work that is being saved can still name the customer, and goes with them.
 */
@Service
public class CustomerErasingService {

    private final ProvenOwner provenOwner;
    private final CustomerRepository customers;
    private final Erasures erasures;
    private final ErasureProperties limits;
    private final UserRepository users;
    private final EmailQueue emails;
    private final AuditLog auditLog;

    CustomerErasingService(
            ProvenOwner provenOwner,
            CustomerRepository customers,
            Erasures erasures,
            ErasureProperties limits,
            UserRepository users,
            EmailQueue emails,
            AuditLog auditLog) {
        this.provenOwner = provenOwner;
        this.customers = customers;
        this.erasures = erasures;
        this.limits = limits;
        this.users = users;
        this.emails = emails;
        this.auditLog = auditLog;
    }

    /**
     * Only a few a day, and every owner is told, because whoever has a stolen password could empty the shop this way
     * instead of closing it.
     *
     * @param provenHash of the password that was just checked, outside of this transaction
     * @return false if the checked password is no longer the current one
     */
    @Transactional
    public boolean erase(SignedInUser me, String provenHash, UUID id) {
        // Erasures of a shop wait for each other here, or several at once would each be the last one of the day.
        if (provenOwner.lockShop(me, provenHash).isEmpty()) {
            return false;
        }
        erasures.waitForNextCustomer(me.shopId(), limits.customersPerDay()).ifPresent(wait -> {
            throw ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, wait);
        });
        customers.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));
        erasures.eraseCustomer(me.shopId(), id);
        auditLog.record(me.userId(), AuditAction.ERASED, AuditSubject.CUSTOMER, id);
        users.findEmailsOfOwners().forEach(email -> emails.add(EmailKind.CUSTOMER_ERASED, email, me.shopId(), null));
        return true;
    }

    /**
     * After a restore, without a limit and without an email. The caller has opened the scope of the shop.
     *
     * @return false if somebody else was faster
     */
    @Transactional
    boolean eraseAgain(UUID shopId, UUID id) {
        boolean found = customers.findAndLock(id).isPresent();
        if (found) {
            erasures.eraseCustomer(shopId, id);
            auditLog.recordBySystem(AuditAction.ERASED, AuditSubject.CUSTOMER, id);
        }
        return found;
    }
}
