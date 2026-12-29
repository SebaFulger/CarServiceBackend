package com.carservice.shop;

import org.jspecify.annotations.Nullable;

/** What owners enter about their shop, in the form it is stored. */
record ShopDetails(
        String name,
        @Nullable String taxId,
        @Nullable String phone,
        @Nullable String address,
        @Nullable String city) {}
