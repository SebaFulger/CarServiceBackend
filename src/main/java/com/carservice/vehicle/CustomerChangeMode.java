package com.carservice.vehicle;

/** Why a vehicle gets another customer. */
enum CustomerChangeMode {
    /** It was sold. Past work keeps the customer who brought it in. */
    TRANSFER,
    /** It was put on the wrong customer, and so was its work. */
    CORRECTION
}
