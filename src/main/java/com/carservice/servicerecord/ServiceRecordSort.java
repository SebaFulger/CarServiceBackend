package com.carservice.servicerecord;

import com.carservice.common.paging.SortField;

enum ServiceRecordSort implements SortField {
    SERVICE_DATE("serviceDate"),
    MILEAGE_KM("mileageKm"),
    TOTAL("total");

    private final String property;

    ServiceRecordSort(String property) {
        this.property = property;
    }

    @Override
    public String property() {
        return property;
    }
}
