package com.carservice.common.paging;

/** Implemented by the enum of sortable fields of a list, so that a client can only name fields we allow. */
public interface SortField {

    /** The entity property behind the name in the API. */
    String property();

    /** Rows without a value come last in both directions. */
    default boolean optional() {
        return false;
    }
}
