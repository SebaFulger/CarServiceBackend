package com.carservice.report;

import java.math.BigDecimal;

record JobsAndTotal(int jobs, BigDecimal total) {

    /** For the query. */
    JobsAndTotal(long jobs, BigDecimal total) {
        this(Math.toIntExact(jobs), total);
    }
}
