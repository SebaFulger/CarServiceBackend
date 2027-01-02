package com.carservice.erasure;

/** Why a customer cannot be erased now, see {@link ErasureLimit}. */
public enum ErasureRefusal {
    /** Too much for today, together with the erasures of the last 24 hours. */
    DAILY_LIMIT,
    /** Too much alone, because too many of the vehicles came from others lately. */
    VEHICLES_MOVED
}
