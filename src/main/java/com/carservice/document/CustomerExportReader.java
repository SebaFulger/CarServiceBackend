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
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleResponse;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reads the export of a customer, which is in the memory as a whole. */
@Service
class CustomerExportReader {

    /** Of each kind. Nobody has that many, and without an end one shop could take the memory from all others. */
    private static final int MOST_ROWS = 10_000;

    private static final Limit ONE_TOO_MANY = Limit.of(MOST_ROWS + 1);

    private final CustomerRepository customers;
    private final CustomerExportRepository rows;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final Clock clock;

    CustomerExportReader(
            CustomerRepository customers,
            CustomerExportRepository rows,
            ShopRepository shops,
            AuditLog auditLog,
            Clock clock) {
        this.customers = customers;
        this.rows = rows;
        this.shops = shops;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /** With one view of the database, so that no total is from before a change and its lines from after it. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    CustomerExportResponse read(UUID shopId, UUID customerId) {
        Customer customer =
                customers.findById(customerId).orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));
        List<Vehicle> vehicles = all(rows.findVehicles(customerId, ONE_TOO_MANY));
        List<ServiceRecordItem> work = all(rows.findWork(customerId, ONE_TOO_MANY));
        List<ExportedAttachmentResponse> attachments = all(rows.findAttachments(customerId, ONE_TOO_MANY));
        Map<UUID, List<WorkLineResponse>> lines = rows.findLines(customerId).stream()
                .collect(groupingBy(ReportLine::serviceRecordId, mapping(ReportLine::line, toList())));
        return new CustomerExportResponse(
                clock.instant(),
                shops.findById(shopId).orElseThrow().getName(),
                CustomerResponse.from(customer, vehicles.size()),
                vehicles.stream()
                        .map(vehicle -> VehicleResponse.from(vehicle, customer))
                        .toList(),
                work.stream()
                        .map(job -> ServiceRecordResponse.from(job, lines.getOrDefault(job.id(), List.of())))
                        .toList(),
                attachments);
    }

    /** Before the answer leaves, because nobody can take back what is out. */
    @Transactional
    void log(SignedInUser me, UUID customerId) {
        auditLog.record(me.userId(), AuditAction.EXPORTED, AuditSubject.CUSTOMER, customerId);
    }

    private static <T> List<T> all(List<T> found) {
        if (found.size() > MOST_ROWS) {
            throw new ApiException(ErrorCode.EXPORT_TOO_LARGE);
        }
        return found;
    }
}
