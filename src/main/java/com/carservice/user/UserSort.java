package com.carservice.user;

import com.carservice.common.paging.SortField;

enum UserSort implements SortField {
    FULL_NAME("fullName"),
    CREATED_AT("createdAt");

    private final String property;

    UserSort(String property) {
        this.property = property;
    }

    @Override
    public String property() {
        return property;
    }
}
