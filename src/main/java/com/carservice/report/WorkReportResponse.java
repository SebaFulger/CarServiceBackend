package com.carservice.report;

import com.carservice.customer.CustomerSummary;
import com.carservice.jobtemplate.JobTemplateSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * @param months every one of the period, also without work
 * @param types the most common first
 * @param customers those with the highest total first
 */
record WorkReportResponse(
        LocalDate from,
        LocalDate to,
        int jobs,
        BigDecimal total,
        List<Month> months,
        List<Type> types,
        int jobsWithoutType,
        List<BestCustomer> customers) {

    record Month(YearMonth month, int jobs, BigDecimal total) {

        /** For the query. */
        Month(int year, int month, long jobs, BigDecimal total) {
            this(YearMonth.of(year, month), Math.toIntExact(jobs), total);
        }

        static Month withoutWork(YearMonth month) {
            return new Month(month, 0, new BigDecimal("0.00"));
        }
    }

    /** Without an amount: a job of two types has one total, which would count twice. */
    record Type(JobTemplateSummary jobTemplate, int jobs) {

        /** For the query. */
        Type(UUID id, String name, long jobs) {
            this(new JobTemplateSummary(id, name), Math.toIntExact(jobs));
        }
    }

    record BestCustomer(CustomerSummary customer, int jobs, BigDecimal total) {

        /** For the query. */
        BestCustomer(UUID id, String name, @Nullable String phone, long jobs, BigDecimal total) {
            this(new CustomerSummary(id, name, phone), Math.toIntExact(jobs), total);
        }
    }
}
