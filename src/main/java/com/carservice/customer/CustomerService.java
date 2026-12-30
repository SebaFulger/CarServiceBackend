package com.carservice.customer;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.search.TextSearch;
import com.carservice.requestkey.KeyedOperation;
import com.carservice.requestkey.RequestKeys;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CustomerService {

    private final CustomerRepository customers;
    private final RequestKeys requestKeys;
    private final AuditLog auditLog;
    private final Clock clock;

    CustomerService(CustomerRepository customers, RequestKeys requestKeys, AuditLog auditLog, Clock clock) {
        this.customers = customers;
        this.requestKeys = requestKeys;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<CustomerResponse> list(@Nullable String text, boolean archived, Pageable page) {
        Specification<Customer> filter = (customer, query, cb) -> cb.and(
                archived ? cb.isNotNull(customer.get("archivedAt")) : cb.isNull(customer.get("archivedAt")),
                text == null ? cb.conjunction() : TextSearch.matches(cb, query, text, customer.get("searchText")));
        Page<Customer> found = customers.findAll(filter, page);
        Map<UUID, Long> vehicles = countVehicles(found.map(Customer::getId).getContent());
        return PageResponse.from(
                found.map(customer -> CustomerResponse.from(customer, vehicles.getOrDefault(customer.getId(), 0L))));
    }

    @Transactional(readOnly = true)
    CustomerResponse get(UUID id) {
        return answer(find(id));
    }

    @Transactional
    CustomerResponse create(SignedInUser me, @Nullable UUID requestKey, CreateCustomerRequest request) {
        return get(requestKeys.once(me, requestKey, KeyedOperation.CREATE_CUSTOMER, () -> add(me, request)));
    }

    private UUID add(SignedInUser me, CreateCustomerRequest request) {
        Customer customer = customers.saveAndFlush(new Customer(request.details(), clock.instant()));
        auditLog.recordChange(
                me.userId(), AuditAction.CREATED, AuditSubject.CUSTOMER, customer.getId(), null, customer.details());
        return customer.getId();
    }

    @Transactional
    CustomerResponse update(SignedInUser me, UUID id, UpdateCustomerRequest request) {
        Customer customer = find(id);
        customer.requireVersion(request.version());
        CustomerDetails before = customer.details();
        customer.updateDetails(request.details(), clock.instant());
        customers.saveAndFlush(customer);
        auditLog.recordChange(me.userId(), AuditAction.UPDATED, AuditSubject.CUSTOMER, id, before, customer.details());
        return answer(customer);
    }

    /** Asked for a second time, both have nothing left to do. The lock makes two at once take turns. */
    @Transactional
    CustomerResponse archive(SignedInUser me, UUID id) {
        Customer customer = customers.findAndLock(id).orElseThrow(CustomerService::notFound);
        if (!customer.isArchived()) {
            customer.archive(clock.instant());
            customers.saveAndFlush(customer);
            auditLog.record(me.userId(), AuditAction.ARCHIVED, AuditSubject.CUSTOMER, id);
        }
        return answer(customer);
    }

    @Transactional
    CustomerResponse restore(SignedInUser me, UUID id) {
        Customer customer = customers.findAndLock(id).orElseThrow(CustomerService::notFound);
        if (customer.isArchived()) {
            customer.restore();
            customers.saveAndFlush(customer);
            auditLog.record(me.userId(), AuditAction.RESTORED, AuditSubject.CUSTOMER, id);
        }
        return answer(customer);
    }

    private CustomerResponse answer(Customer customer) {
        long vehicles = countVehicles(List.of(customer.getId())).getOrDefault(customer.getId(), 0L);
        return CustomerResponse.from(customer, vehicles);
    }

    private Map<UUID, Long> countVehicles(List<UUID> customerIds) {
        return customers.countVehicles(customerIds).stream()
                .collect(Collectors.toMap(OwnedVehicles::customerId, OwnedVehicles::count));
    }

    private Customer find(UUID id) {
        return customers.findById(id).orElseThrow(CustomerService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.CUSTOMER_NOT_FOUND);
    }
}
