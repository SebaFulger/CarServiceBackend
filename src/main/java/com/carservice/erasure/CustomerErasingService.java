package com.carservice.erasure;

import com.carservice.appointment.BusyMechanics;
import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.CustomerRepository;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.OwnersToTell;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases customers. Each is locked first, so that of two who ask at once the second finds nobody, and logs nothing. The
 * lock is the one that the database takes too: work that is being saved can still name the customer, and goes with them.
 */
@Service
public class CustomerErasingService {

    private final ProvenCaller provenCaller;
    private final BusyMechanics mechanics;
    private final CustomerRepository customers;
    private final CustomerErasureRepository counts;
    private final Erasures erasures;
    private final ErasureLimit limit;
    private final OwnersToTell owners;
    private final EmailQueue emails;
    private final AuditLog auditLog;

    CustomerErasingService(
            ProvenCaller provenCaller,
            BusyMechanics mechanics,
            CustomerRepository customers,
            CustomerErasureRepository counts,
            Erasures erasures,
            ErasureLimit limit,
            OwnersToTell owners,
            EmailQueue emails,
            AuditLog auditLog) {
        this.provenCaller = provenCaller;
        this.mechanics = mechanics;
        this.customers = customers;
        this.counts = counts;
        this.erasures = erasures;
        this.limit = limit;
        this.owners = owners;
        this.emails = emails;
        this.auditLog = auditLog;
    }

    /** For the question before an erasure, which decides again under its locks. */
    @Transactional(readOnly = true)
    public CustomerErasureResponse preview(SignedInUser me, UUID id) {
        ErasureSize size = counts.count(id).orElseThrow(CustomerErasingService::notFound);
        return CustomerErasureResponse.from(size, limit.preview(me.shopId(), id).orElse(null));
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
        if (provenCaller.lockAsOwner(me, provenHash).isEmpty()) {
            return false;
        }
        // The database deletes jobs and appointments later, and whoever books one of those hours has to wait here.
        mechanics.lockThoseOfCustomer(id);
        // And whoever gives this customer a vehicle waits here, so it is counted or stays where it was.
        customers.findAndLock(id).orElseThrow(CustomerErasingService::notFound);
        limit.require(me.shopId(), id);
        erasures.eraseCustomer(me.shopId(), id);
        auditLog.record(me.userId(), AuditAction.ERASED, AuditSubject.CUSTOMER, id);
        owners.findEmails().forEach(email -> emails.add(EmailKind.CUSTOMER_ERASED, email, me.shopId(), null));
        return true;
    }

    /**
     * After a restore, without a limit and without an email. The caller has opened the scope of the shop.
     *
     * @return false if somebody else was faster
     */
    @Transactional
    boolean eraseAgain(UUID shopId, UUID id) {
        mechanics.lockThoseOfCustomer(id);
        boolean found = customers.findAndLock(id).isPresent();
        if (found) {
            erasures.eraseCustomer(shopId, id);
            auditLog.recordBySystem(AuditAction.ERASED, AuditSubject.CUSTOMER, id);
        }
        return found;
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.CUSTOMER_NOT_FOUND);
    }
}
