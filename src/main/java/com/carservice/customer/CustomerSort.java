package com.carservice.customer;

import com.carservice.common.paging.SortField;

enum CustomerSort implements SortField {
    NAME("name"),
    CREATED_AT("createdAt");

    private final String property;

    CustomerSort(String property) {
        this.property = property;
    }

    @Override
    public String property() {
        return property;
    }
}
