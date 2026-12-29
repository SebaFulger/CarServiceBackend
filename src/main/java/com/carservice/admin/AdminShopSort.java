package com.carservice.admin;

/** The columns come from here alone, because they are written into the statement. */
enum AdminShopSort {
    NAME("name COLLATE \"ro-x-icu\""),
    CREATED_AT("created_at");

    private final String column;

    AdminShopSort(String column) {
        this.column = column;
    }

    String column() {
        return column;
    }
}
