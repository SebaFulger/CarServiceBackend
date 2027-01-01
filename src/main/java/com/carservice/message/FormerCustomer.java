package com.carservice.message;

import com.carservice.customer.Customer;
import com.carservice.customer.CustomerSummary;
import java.time.LocalDate;

/** Who still counts on an appointment that somebody else has by now. */
record FormerCustomer(CustomerSummary customer, LocalDate day) {

    /** For the query. */
    FormerCustomer(Customer customer, LocalDate day) {
        this(CustomerSummary.from(customer), day);
    }
}
