package com.carservice.erasure;

import com.carservice.customer.Customer;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface CustomerErasureRepository extends Repository<Customer, UUID> {

    /** By the same rule as {@link Erasures#eraseCustomer}: whatever belongs to the vehicles that the customer owns now. */
    @Query("""
            select new com.carservice.erasure.CustomerErasureResponse(
                cast((select count(v) from Vehicle v where v.customerId = c.id) as integer),
                cast((select count(r) from ServiceRecord r join Vehicle v on v.id = r.vehicleId
                       where v.customerId = c.id) as integer),
                cast((select count(a) from Attachment a join Vehicle v on v.id = a.vehicleId
                       where v.customerId = c.id) as integer))
            from Customer c
            where c.id = :customerId""")
    Optional<CustomerErasureResponse> count(UUID customerId);
}
