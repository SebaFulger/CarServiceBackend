package com.carservice.message;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.sms.MobileNumber;
import com.carservice.sms.SmsGateway;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** Finds out how customers can be written to: consent, address, and whether that address was refused before. */
@Component
class Channels {

    /** PostgreSQL takes 65,535 values in a statement, and a shop can have more customers to tell. */
    private static final int AT_ONCE = 1_000;

    private final CustomerRepository customers;
    private final CustomerMessageRepository messages;
    private final boolean smsAvailable;

    Channels(CustomerRepository customers, CustomerMessageRepository messages, Optional<SmsGateway> sms) {
        this.customers = customers;
        this.messages = messages;
        this.smsAvailable = sms.isPresent();
    }

    boolean haveSms() {
        return smsAvailable;
    }

    Reach reachOf(Customer customer) {
        return reachOf(List.of(customer)).get(customer.getId());
    }

    Map<UUID, Reach> reachOf(Set<UUID> customerIds) {
        List<UUID> ids = List.copyOf(customerIds);
        Map<UUID, Reach> found = new HashMap<>();
        for (int from = 0; from < ids.size(); from += AT_ONCE) {
            found.putAll(reachOf(customers.findByIdIn(ids.subList(from, Math.min(from + AT_ONCE, ids.size())))));
        }
        return found;
    }

    private Map<UUID, Reach> reachOf(List<Customer> some) {
        Set<String> refused = messages.findRefused(
                some.stream().flatMap(Channels::addressesOf).collect(toSet()));
        return some.stream().collect(toMap(Customer::getId, customer -> reachOf(customer, refused)));
    }

    private Reach reachOf(Customer customer, Set<String> refused) {
        String email = customer.agreesToEmail() ? customer.getEmail() : null;
        String phone = smsAvailable && customer.agreesToSms() ? customer.getPhone() : null;
        return new Reach(
                customer.agreesToEmail() || customer.agreesToSms(),
                customer.prefersSms(),
                email,
                email != null && refused.contains(email),
                phone,
                mobileOf(phone).filter(number -> !refused.contains(number)).orElse(null),
                addressesOf(customer).toList());
    }

    /** As a message has them: an email as it is stored, in small letters, and a phone as {@link MobileNumber} writes it. */
    private static Stream<String> addressesOf(Customer customer) {
        return Stream.concat(Stream.ofNullable(customer.getEmail()), mobileOf(customer.getPhone()).stream());
    }

    private static Optional<String> mobileOf(@Nullable String phone) {
        return Optional.ofNullable(phone).flatMap(MobileNumber::find);
    }
}
