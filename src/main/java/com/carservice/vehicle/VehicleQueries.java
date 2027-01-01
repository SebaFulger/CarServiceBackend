package com.carservice.vehicle;

import com.carservice.common.search.TextSearch;
import com.carservice.customer.Customer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.query.QueryUtils;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

/** Reads vehicles with the customer who owns them now, always in one query. */
@Repository
class VehicleQueries {

    private final EntityManager entityManager;
    private final CriteriaBuilder cb;

    VehicleQueries(EntityManager entityManager) {
        this.entityManager = entityManager;
        this.cb = entityManager.getCriteriaBuilder();
    }

    Optional<VehicleResponse> find(UUID id) {
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<Vehicle> vehicle = query.from(Vehicle.class);
        query.multiselect(vehicle, ownerOf(vehicle)).where(cb.equal(vehicle.get("id"), id));
        return entityManager
                .createQuery(query)
                .getResultStream()
                .map(VehicleQueries::response)
                .findFirst();
    }

    Page<VehicleResponse> findAll(@Nullable String text, @Nullable UUID customerId, Pageable page) {
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<Vehicle> vehicle = query.from(Vehicle.class);
        Join<Vehicle, Customer> owner = ownerOf(vehicle);
        query.multiselect(vehicle, owner)
                .where(matching(query, text, customerId, vehicle, owner))
                .orderBy(ordered(page.getSort(), vehicle, owner));
        List<VehicleResponse> items = entityManager
                .createQuery(query)
                .setFirstResult(Math.toIntExact(page.getOffset()))
                .setMaxResults(page.getPageSize())
                .getResultStream()
                .map(VehicleQueries::response)
                .toList();
        return PageableExecutionUtils.getPage(items, page, () -> count(text, customerId));
    }

    private long count(@Nullable String text, @Nullable UUID customerId) {
        CriteriaQuery<Long> query = cb.createQuery(Long.class);
        Root<Vehicle> vehicle = query.from(Vehicle.class);
        query.select(cb.count(vehicle)).where(matching(query, text, customerId, vehicle, ownerOf(vehicle)));
        return entityManager.createQuery(query).getSingleResult();
    }

    private static Join<Vehicle, Customer> ownerOf(Root<Vehicle> vehicle) {
        Join<Vehicle, Customer> owner = vehicle.join(Customer.class, JoinType.LEFT);
        owner.on(owner.get("id").equalTo(vehicle.get("customerId")));
        return owner;
    }

    private Predicate[] matching(
            CriteriaQuery<?> query,
            @Nullable String text,
            @Nullable UUID customerId,
            Root<Vehicle> vehicle,
            Join<Vehicle, Customer> owner) {
        List<Predicate> conditions = new ArrayList<>();
        if (customerId != null) {
            conditions.add(cb.equal(vehicle.get("customerId"), customerId));
        }
        if (text != null) {
            conditions.add(TextSearch.matches(cb, query, text, vehicle.get("searchText"), owner.get("searchText")));
        }
        return conditions.toArray(Predicate[]::new);
    }

    private List<Order> ordered(Sort sort, Root<Vehicle> vehicle, Join<Vehicle, Customer> owner) {
        return sort.stream()
                .flatMap(by -> by.getProperty().equals(VehicleSort.CUSTOMER_NAME.property())
                        ? QueryUtils.toOrders(Sort.by(by.withProperty("name")), owner, cb).stream()
                        : QueryUtils.toOrders(Sort.by(by), vehicle, cb).stream())
                .toList();
    }

    private static VehicleResponse response(Tuple found) {
        return VehicleResponse.from(found.get(0, Vehicle.class), found.get(1, Customer.class));
    }
}
