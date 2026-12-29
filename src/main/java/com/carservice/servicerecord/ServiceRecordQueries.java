package com.carservice.servicerecord;

import com.carservice.common.search.TextSearch;
import com.carservice.customer.Customer;
import com.carservice.user.User;
import com.carservice.vehicle.Vehicle;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.query.QueryUtils;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

/**
 * Reads service records with the vehicle, the customer and the mechanic they name, always in one query. The join finds colleagues
 * who have left as well, because {@link User} handles its own deletion mark.
 */
@Repository
class ServiceRecordQueries {

    private final EntityManager entityManager;
    private final CriteriaBuilder cb;

    ServiceRecordQueries(EntityManager entityManager) {
        this.entityManager = entityManager;
        this.cb = entityManager.getCriteriaBuilder();
    }

    Optional<ServiceRecordItem> find(UUID id) {
        var query = cb.createQuery(ServiceRecordItem.class);
        Root<ServiceRecord> work = query.from(ServiceRecord.class);
        select(query, work, vehicleOf(work), customerOf(work)).where(cb.equal(work.get("id"), id));
        return entityManager.createQuery(query).getResultStream().findFirst();
    }

    Page<ServiceRecordItem> findAll(ServiceRecordFilter filter, Pageable page) {
        var query = cb.createQuery(ServiceRecordItem.class);
        Root<ServiceRecord> work = query.from(ServiceRecord.class);
        Join<ServiceRecord, Vehicle> vehicle = vehicleOf(work);
        Join<ServiceRecord, Customer> customer = customerOf(work);
        select(query, work, vehicle, customer)
                .where(matching(query, filter, work, vehicle, customer))
                .orderBy(QueryUtils.toOrders(page.getSort(), work, cb));
        List<ServiceRecordItem> items = entityManager
                .createQuery(query)
                .setFirstResult(Math.toIntExact(page.getOffset()))
                .setMaxResults(page.getPageSize())
                .getResultList();
        return PageableExecutionUtils.getPage(items, page, () -> count(filter));
    }

    private long count(ServiceRecordFilter filter) {
        var query = cb.createQuery(Long.class);
        Root<ServiceRecord> work = query.from(ServiceRecord.class);
        query.select(cb.count(work)).where(matching(query, filter, work, vehicleOf(work), customerOf(work)));
        return entityManager.createQuery(query).getSingleResult();
    }

    private static Join<ServiceRecord, Vehicle> vehicleOf(Root<ServiceRecord> work) {
        Join<ServiceRecord, Vehicle> vehicle = work.join(Vehicle.class);
        vehicle.on(vehicle.get("id").equalTo(work.get("vehicleId")));
        return vehicle;
    }

    private static Join<ServiceRecord, Customer> customerOf(Root<ServiceRecord> work) {
        Join<ServiceRecord, Customer> customer = work.join(Customer.class, JoinType.LEFT);
        customer.on(customer.get("id").equalTo(work.get("customerId")));
        return customer;
    }

    private CriteriaQuery<ServiceRecordItem> select(
            CriteriaQuery<ServiceRecordItem> query,
            Root<ServiceRecord> work,
            Join<ServiceRecord, Vehicle> vehicle,
            Join<ServiceRecord, Customer> customer) {
        Join<ServiceRecord, User> mechanic = work.join(User.class);
        mechanic.on(mechanic.get("id").equalTo(work.get("mechanicId")));
        return query.select(cb.construct(
                ServiceRecordItem.class,
                work.get("id"),
                vehicle.get("id"),
                vehicle.get("licensePlate"),
                vehicle.get("brand"),
                vehicle.get("model"),
                customer.get("id"),
                customer.get("name"),
                customer.get("phone"),
                mechanic.get("id"),
                mechanic.get("fullName"),
                work.get("serviceDate"),
                work.get("mileageKm"),
                work.get("description"),
                work.get("status"),
                work.get("warrantyNote"),
                work.get("total"),
                work.get("createdAt"),
                work.get("updatedAt"),
                work.get("version")));
    }

    private Predicate[] matching(
            CriteriaQuery<?> query,
            ServiceRecordFilter filter,
            Root<ServiceRecord> work,
            Join<ServiceRecord, Vehicle> vehicle,
            Join<ServiceRecord, Customer> customer) {
        List<Predicate> conditions = new ArrayList<>();
        if (filter.vehicleId() != null) {
            conditions.add(cb.equal(work.get("vehicleId"), filter.vehicleId()));
        }
        if (filter.customerId() != null) {
            conditions.add(cb.equal(work.get("customerId"), filter.customerId()));
        }
        if (filter.status() != null) {
            conditions.add(cb.equal(work.get("status"), filter.status()));
        }
        if (filter.mechanicId() != null) {
            conditions.add(cb.equal(work.get("mechanicId"), filter.mechanicId()));
        }
        if (filter.from() != null) {
            conditions.add(cb.greaterThanOrEqualTo(work.get("serviceDate"), filter.from()));
        }
        if (filter.to() != null) {
            conditions.add(cb.lessThanOrEqualTo(work.get("serviceDate"), filter.to()));
        }
        if (filter.text() != null) {
            conditions.add(TextSearch.matches(
                    cb,
                    query,
                    filter.text(),
                    work.get("searchText"),
                    vehicle.get("searchText"),
                    customer.get("searchText")));
        }
        return conditions.toArray(Predicate[]::new);
    }
}
