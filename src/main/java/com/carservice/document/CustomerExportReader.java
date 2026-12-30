package com.carservice.document;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.customer.CustomerResponse;
import com.carservice.servicerecord.ServiceRecordItem;
import com.carservice.servicerecord.ServiceRecordResponse;
import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the export of a customer in parts. Each method is a short transaction, whatever the client on the other side
 * takes.
 */
@Service
class CustomerExportReader {

    /** Of each kind. Nobody has that many. */
    private static final int MOST_ROWS = 10_000;

    private static final Limit ONE_TOO_MANY = Limit.of(MOST_ROWS + 1);

    private final CustomerRepository customers;
    private final CustomerExportRepository rows;
    private final ReportRepository reports;
    private final ShopRepository shops;
    private final AuditLog auditLog;

    CustomerExportReader(
            CustomerRepository customers,
            CustomerExportRepository rows,
            ReportRepository reports,
            ShopRepository shops,
            AuditLog auditLog) {
        this.customers = customers;
        this.rows = rows;
        this.reports = reports;
        this.shops = shops;
        this.auditLog = auditLog;
    }

    /** Logged before the first byte leaves, because nobody can take back what is out. */
    @Transactional
    CustomerExportStart start(SignedInUser me, UUID customerId) {
        Customer customer =
                customers.findById(customerId).orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));
        List<UUID> vehicles = all(rows.findVehicles(customerId, ONE_TOO_MANY));
        var start = new CustomerExportStart(
                shops.findById(me.shopId()).orElseThrow().getName(),
                CustomerResponse.from(customer, vehicles.size()),
                vehicles,
                all(rows.findWork(customerId, ONE_TOO_MANY)),
                all(rows.findAttachments(customerId, ONE_TOO_MANY)));
        auditLog.record(me.userId(), AuditAction.EXPORTED, AuditSubject.CUSTOMER, customerId);
        return start;
    }

    @Transactional(readOnly = true)
    List<VehicleResponse> readVehicles(UUID customerId, List<UUID> ids) {
        Customer customer = customers.findById(customerId).orElse(null);
        return rows.readVehicles(customerId, ids).stream()
                .map(vehicle -> VehicleResponse.from(vehicle, customer))
                .toList();
    }

    /** With one view of the database, so that no total is from before a change and its lines from after it. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<ServiceRecordResponse> readServiceRecords(UUID customerId, List<UUID> ids) {
        List<ServiceRecordItem> work = rows.readWork(customerId, ids);
        Map<UUID, List<WorkLineResponse>> lines =
                reports.findLines(work.stream().map(ServiceRecordItem::id).toList()).stream()
                        .collect(groupingBy(ReportLine::serviceRecordId, mapping(ReportLine::line, toList())));
        return work.stream()
                .map(job -> ServiceRecordResponse.from(job, lines.getOrDefault(job.id(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    List<ExportedAttachmentResponse> readAttachments(UUID customerId, List<UUID> ids) {
        return rows.readAttachments(customerId, ids);
    }

    private static List<UUID> all(List<UUID> found) {
        if (found.size() > MOST_ROWS) {
            throw new ApiException(ErrorCode.EXPORT_TOO_LARGE);
        }
        return found;
    }
}
