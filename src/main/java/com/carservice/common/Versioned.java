package com.carservice.common;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;

/** A row that two people can have open for editing at the same time. */
public interface Versioned {

    Integer getVersion();

    /** Refuses a change that is based on an older version than the stored one. */
    default void requireVersion(int basedOn) {
        if (getVersion() != basedOn) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
    }
}
