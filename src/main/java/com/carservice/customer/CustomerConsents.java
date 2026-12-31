package com.carservice.customer;

import com.carservice.audit.AuditLog;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What customers themselves decide about messages. The version moves on, so no open form can give a consent back. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CustomerConsents {

    private final CustomerRepository customers;
    private final AuditLog auditLog;
    private final Clock clock;

    CustomerConsents(CustomerRepository customers, AuditLog auditLog, Clock clock) {
        this.customers = customers;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /**
     * Takes all of them back at once. A second time changes nothing.
     *
     * @return false if there is no such customer
     */
    public boolean takeBackAll(UUID customerId) {
        Customer customer = customers.findAndLock(customerId).orElse(null);
        if (customer == null) {
            return false;
        }
        if (customer.agreesToAnything() || customer.getMessagesStoppedAt() == null) {
            CustomerDetails before = customer.details();
            customer.stopMessages(clock.instant());
            customers.saveAndFlush(customer);
            auditLog.recordChangeByCustomer(customerId, before, customer.details());
        }
        return true;
    }
}
