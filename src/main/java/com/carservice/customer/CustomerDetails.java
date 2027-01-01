package com.carservice.customer;

import org.jspecify.annotations.Nullable;

/** What people enter about a customer, in the form it is stored. */
record CustomerDetails(
        String name,
        @Nullable String phone,
        @Nullable String email,
        @Nullable String address,
        @Nullable String notes,
        @Nullable ContactChannel preferredChannel,
        boolean smsConsent,
        boolean emailConsent,
        boolean marketingConsent) {}
