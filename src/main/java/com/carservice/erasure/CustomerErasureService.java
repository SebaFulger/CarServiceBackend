package com.carservice.erasure;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.CustomerRepository;
import com.carservice.tenancy.SignedInUser;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases customers. Each is locked first, so that of two who ask at once the second finds nobody, and logs nothing. The
 * lock is the one that the database takes too: work that is being saved can still name the customer, and goes with them.
 */
@Service
class CustomerErasureService {

    private final CustomerRepository customers;
    private final Erasures erasures;
    private final AuditLog auditLog;

    CustomerErasureService(CustomerRepository customers, Erasures erasures, AuditLog auditLog) {
        this.customers = customers;
        this.erasures = erasures;
        this.auditLog = auditLog;
    }

    @Transactional
    void erase(SignedInUser me, UUID id) {
        customers.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));
        erasures.eraseCustomer(me.shopId(), id);
        auditLog.record(me.userId(), AuditAction.ERASED, AuditSubject.CUSTOMER, id);
    }

    /**
     * After a restore. The caller has opened the scope of the shop.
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
