package com.carservice.message;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import com.carservice.appointment.MessageBarrier;
import com.carservice.common.MailboxKey;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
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
    private final boolean smsConfigured;
    private final FeatureSwitches switches;

    Channels(
            CustomerRepository customers,
            CustomerMessageRepository messages,
            Optional<SmsGateway> sms,
            FeatureSwitches switches) {
        this.customers = customers;
        this.messages = messages;
        this.smsConfigured = sms.isPresent();
        this.switches = switches;
    }

    boolean haveSms() {
        return smsConfigured && switches.isOn(Feature.SMS);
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
        boolean smsAvailable = haveSms();
        return some.stream().collect(toMap(Customer::getId, customer -> reachOf(customer, refused, smsAvailable)));
    }

    private static Reach reachOf(Customer customer, Set<String> refused, boolean smsAvailable) {
        String email = customer.agreesToEmail() ? customer.getEmail() : null;
        String phone = smsAvailable && customer.agreesToSms() ? customer.getPhone() : null;
        String mobile = mobileOf(phone).orElse(null);
        boolean phoneRefused = mobile != null && refused.contains(mobile);
        return new Reach(
                customer.isArchived(),
                refusalOf(customer),
                customer.prefersSms(),
                email,
                email != null && refused.contains(MailboxKey.of(email)),
                !smsAvailable && email == null && customer.agreesToSms() && customer.getPhone() != null,
                phone,
                phoneRefused,
                phoneRefused ? null : mobile,
                addressesOf(customer).toList());
    }

    private static @Nullable MessageBarrier refusalOf(Customer customer) {
        if (customer.agreesToEmail() || customer.agreesToSms()) {
            return null;
        }
        return customer.getMessagesStoppedAt() == null ? MessageBarrier.NO_CONSENT : MessageBarrier.STOPPED;
    }

    /** To compare with those of messages: an email as {@link MailboxKey} has it, and a phone as {@link MobileNumber} writes it. */
    private static Stream<String> addressesOf(Customer customer) {
        return Stream.concat(
                Stream.ofNullable(customer.getEmail()).map(MailboxKey::of), mobileOf(customer.getPhone()).stream());
    }

    private static Optional<String> mobileOf(@Nullable String phone) {
        return Optional.ofNullable(phone).flatMap(MobileNumber::find);
    }
}
