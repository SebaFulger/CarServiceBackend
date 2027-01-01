package com.carservice.customer;

import com.carservice.audit.AuditLog;
import com.carservice.common.MailboxKey;
import com.carservice.common.PhoneKey;
import com.carservice.common.PhoneNumbers;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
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

    /**
     * Who shares an address.
     *
     * @param emails as {@link MailboxKey} has them
     * @param phones whole fields, as {@link PhoneKey} has them
     * @param numbers a pattern for each number in them, because another customer may have it next to a second one
     */
    private record Addresses(List<String> emails, List<String> phones, String numbers) {

        private static final int WITHOUT_ZERO = 9;

        /** @param used by a message, or null */
        static Addresses of(Customer customer, @Nullable String used) {
            boolean email = used != null && used.contains("@");
            List<String> phones = Stream.of(customer.details().phone(), email ? null : used)
                    .filter(Objects::nonNull)
                    .toList();
            return new Addresses(
                    Stream.of(customer.getEmail(), email ? used : null)
                            .filter(Objects::nonNull)
                            .map(MailboxKey::of)
                            .toList(),
                    phones.stream()
                            .map(PhoneKey::of)
                            .filter(key -> !key.isEmpty())
                            .toList(),
                    patternOf(phones));
        }

        /** The end of each number, which is the same with and without the code of the country. */
        private static String patternOf(List<String> phones) {
            String ends = phones.stream()
                    .flatMap(phone -> PhoneNumbers.in(phone).numbers().stream())
                    .map(PhoneKey::of)
                    .filter(key -> key.length() >= WITHOUT_ZERO)
                    .map(key -> key.substring(key.length() - WITHOUT_ZERO))
                    .distinct()
                    .collect(Collectors.joining("|"));
            // A key has only digits, so nobody has this one.
            return ends.isEmpty() ? "x" : ends;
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
            List<Customer> some = customers.findAndLockToStop(
                    customerId, addresses.emails(), addresses.phones(), addresses.numbers(), Limit.of(AT_ONCE));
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
            return !customers.isAnybodyReachedAt(
                    customerId, addresses.emails(), addresses.phones(), addresses.numbers());
        });
    }

    /** When somebody else with the same email or phone said no last. */
    public Optional<Instant> findStopOfOthers(Customer customer) {
        Addresses addresses = Addresses.of(customer, null);
        return customers.findLastStopOfOthers(
                customer.getId(), addresses.emails(), addresses.phones(), addresses.numbers());
    }
}
