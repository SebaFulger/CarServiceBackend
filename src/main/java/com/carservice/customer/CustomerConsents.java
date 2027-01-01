package com.carservice.customer;

import com.carservice.audit.AuditLog;
import com.carservice.common.PhoneKey;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What customers themselves decide about messages. A person says no and not a row, so it counts for everybody in the shop with
 * the same address: couples share one, and duplicates happen (ADR 0024).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CustomerConsents {

    /** In one transaction. A shop can note one address any number of times. */
    private static final int AT_ONCE = 200;

    /** Who shares an address: emails as they are stored, in small letters, and phones as {@link PhoneKey} has them. */
    private record Addresses(List<String> emails, List<String> phones) {

        /** @param used by a message, or null */
        static Addresses of(Customer customer, @Nullable String used) {
            boolean email = used != null && used.contains("@");
            return new Addresses(
                    Stream.of(customer.getEmail(), email ? used : null)
                            .filter(Objects::nonNull)
                            .toList(),
                    Stream.of(customer.details().phone(), email ? null : used)
                            .filter(Objects::nonNull)
                            .map(PhoneKey::of)
                            .filter(key -> !key.isEmpty())
                            .toList());
        }
    }

    private final CustomerRepository customers;
    private final AuditLog auditLog;
    private final Clock clock;

    CustomerConsents(CustomerRepository customers, AuditLog auditLog, Clock clock) {
        this.customers = customers;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /**
     * Takes back all of them at once, of some customers with the same address. The version of each moves on, so no open form
     * can give a consent back. Ask again until nobody is left.
     *
     * @param address that the message was sent to, or null
     * @return whose were taken back, or empty if there is no such customer
     */
    public Optional<List<UUID>> takeBackSome(UUID customerId, @Nullable String address) {
        return customers.findById(customerId).map(customer -> {
            Addresses addresses = Addresses.of(customer, address);
            List<Customer> some =
                    customers.findAndLockToStop(customerId, addresses.emails(), addresses.phones(), Limit.of(AT_ONCE));
            some.forEach(this::takeBack);
            return some.stream().map(Customer::getId).toList();
        });
    }

    private void takeBack(Customer customer) {
        CustomerDetails before = customer.details();
        customer.stopMessages(clock.instant());
        customers.saveAndFlush(customer);
        auditLog.recordChangeByCustomer(customer.getId(), before, customer.details());
    }

    /** @return whether nobody with the same address agrees to anything any more, or empty if there is no such customer */
    public Optional<Boolean> isTakenBack(UUID customerId, @Nullable String address) {
        return customers.findById(customerId).map(customer -> {
            Addresses addresses = Addresses.of(customer, address);
            return !customers.isAnybodyReachedAt(customerId, addresses.emails(), addresses.phones());
        });
    }
}
