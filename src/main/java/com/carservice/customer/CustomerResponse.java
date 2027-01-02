package com.carservice.customer;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record CustomerResponse(
        UUID id,
        String name,
        @Nullable String phone,
        @Nullable String email,
        @Nullable String address,
        @Nullable String notes,
        @Nullable ContactChannel preferredChannel,
        @Nullable Instant smsConsentAt,
        @Nullable Instant emailConsentAt,
        @Nullable Instant marketingConsentAt,
        @Nullable Instant messagesStoppedAt,
        int vehicleCount,
        @Nullable Instant archivedAt,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    public static CustomerResponse from(Customer customer, long vehicleCount) {
        CustomerDetails details = customer.details();
        return new CustomerResponse(
                customer.getId(),
                details.name(),
                details.phone(),
                details.email(),
                details.address(),
                details.notes(),
                details.preferredChannel(),
                customer.getSmsConsentAt(),
                customer.getEmailConsentAt(),
                customer.getMarketingConsentAt(),
                customer.getMessagesStoppedAt(),
                Math.toIntExact(vehicleCount),
                customer.getArchivedAt(),
                customer.getCreatedAt(),
                customer.getUpdatedAt(),
                customer.getVersion());
    }
}
