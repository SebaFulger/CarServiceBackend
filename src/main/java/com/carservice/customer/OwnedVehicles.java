package com.carservice.customer;

import java.util.UUID;

/** How many vehicles a customer has now. */
public record OwnedVehicles(UUID customerId, long count) {}
