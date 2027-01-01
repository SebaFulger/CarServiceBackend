package com.carservice.customer;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A customer as vehicles and work name them. */
public record CustomerSummary(
        UUID id, String name, @Nullable String phone) {

    public static CustomerSummary from(Customer customer) {
        CustomerDetails details = customer.details();
        return new CustomerSummary(customer.getId(), details.name(), details.phone());
    }
}
