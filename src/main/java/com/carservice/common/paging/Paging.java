package com.carservice.common.paging;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;

/** The paging rules every list shares. */
public final class Paging {

    public static final int LAST_PAGE = 10_000;
    public static final int MAX_SIZE = 100;
    public static final String DEFAULT_SIZE = "20";

    private Paging() {}

    /** Equal values follow the id in the same direction, so that pages do not overlap. */
    public static Pageable page(int page, int size, SortField field, SortDirection direction) {
        Direction order = direction == SortDirection.ASC ? Direction.ASC : Direction.DESC;
        Sort.Order byField = new Sort.Order(order, field.property());
        // Only where it matters: PostgreSQL cannot use an index for an order that names nulls differently.
        if (field.optional()) {
            byField = byField.nullsLast();
        }
        return PageRequest.of(page, size, Sort.by(byField, new Sort.Order(order, "id")));
    }
}
