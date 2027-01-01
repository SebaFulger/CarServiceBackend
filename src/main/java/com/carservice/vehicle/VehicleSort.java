package com.carservice.vehicle;

import com.carservice.common.paging.SortField;

enum VehicleSort implements SortField {
    CREATED_AT("createdAt", false),
    LICENSE_PLATE("licensePlate", false),
    BRAND("brand", false),
    YEAR("year", true),
    /** Of the customer who owns the vehicle, not of the vehicle itself. */
    CUSTOMER_NAME("customerName", true);

    private final String property;
    private final boolean optional;

    VehicleSort(String property, boolean optional) {
        this.property = property;
        this.optional = optional;
    }

    @Override
    public String property() {
        return property;
    }

    @Override
    public boolean optional() {
        return optional;
    }
}
