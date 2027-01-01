package com.carservice.document;

import com.carservice.common.search.TextSearch;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerSummary;
import com.carservice.document.SearchResultsResponse.FoundServiceRecord;
import com.carservice.document.SearchResultsResponse.FoundVehicle;
import com.carservice.servicerecord.ServiceRecord;
import com.carservice.vehicle.Vehicle;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Root;
import java.util.List;
import org.springframework.stereotype.Repository;

/** Search as you type: the first few of each kind, and no count of the rest, which would have to read everything. */
@Repository
class SearchQueries {

    private static final int OF_EACH = 5;

    private final EntityManager entityManager;
    private final CriteriaBuilder cb;

    SearchQueries(EntityManager entityManager) {
        this.entityManager = entityManager;
        this.cb = entityManager.getCriteriaBuilder();
    }

    /** By name, without the archived ones. */
    List<CustomerSummary> findCustomers(String text) {
        CriteriaQuery<CustomerSummary> query = cb.createQuery(CustomerSummary.class);
        Root<Customer> customer = query.from(Customer.class);
        query.select(cb.construct(
                        CustomerSummary.class, customer.get("id"), customer.get("name"), customer.get("phone")))
                .where(
                        cb.isNull(customer.get("archivedAt")),
                        TextSearch.matches(cb, query, text, customer.get("searchText")))
                .orderBy(cb.asc(customer.get("name")), cb.asc(customer.get("id")));
        return firstOf(query);
    }

    /** The newest first, as in their list. Also by the name, phone and email of the owner. */
    List<FoundVehicle> findVehicles(String text) {
        CriteriaQuery<FoundVehicle> query = cb.createQuery(FoundVehicle.class);
        Root<Vehicle> vehicle = query.from(Vehicle.class);
        Join<Vehicle, Customer> owner = vehicle.join(Customer.class, JoinType.LEFT);
        owner.on(owner.get("id").equalTo(vehicle.get("customerId")));
        query.select(cb.construct(
                        FoundVehicle.class,
                        vehicle.get("id"),
                        vehicle.get("licensePlate"),
                        vehicle.get("brand"),
                        vehicle.get("model"),
                        owner.get("name")))
                .where(TextSearch.matches(cb, query, text, vehicle.get("searchText"), owner.get("searchText")))
                .orderBy(cb.desc(vehicle.get("createdAt")), cb.desc(vehicle.get("id")));
        return firstOf(query);
    }

    /** By description, the newest first. */
    List<FoundServiceRecord> findServiceRecords(String text) {
        CriteriaQuery<FoundServiceRecord> query = cb.createQuery(FoundServiceRecord.class);
        Root<ServiceRecord> work = query.from(ServiceRecord.class);
        Join<ServiceRecord, Vehicle> vehicle = work.join(Vehicle.class);
        vehicle.on(vehicle.get("id").equalTo(work.get("vehicleId")));
        query.select(cb.construct(
                        FoundServiceRecord.class,
                        work.get("id"),
                        vehicle.get("id"),
                        vehicle.get("licensePlate"),
                        vehicle.get("brand"),
                        vehicle.get("model"),
                        work.get("serviceDate"),
                        work.get("description")))
                .where(TextSearch.matches(cb, query, text, work.get("searchText")))
                .orderBy(cb.desc(work.get("serviceDate")), cb.desc(work.get("id")));
        return firstOf(query);
    }

    private <T> List<T> firstOf(CriteriaQuery<T> query) {
        return entityManager.createQuery(query).setMaxResults(OF_EACH).getResultList();
    }
}
