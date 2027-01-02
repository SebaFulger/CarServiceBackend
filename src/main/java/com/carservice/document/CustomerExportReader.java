package com.carservice.document;

import com.carservice.appointment.AppointmentResponse;
import com.carservice.appointment.AppointmentService;
import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.customer.CustomerResponse;
import com.carservice.message.CustomerMessageResponse;
import com.carservice.message.CustomerMessageService;
import com.carservice.servicerecord.ServiceRecordResponse;
import com.carservice.servicerecord.WorkLines;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleResponse;
import java.util.List;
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
    private final WorkLines lines;
    private final AppointmentService appointments;
    private final CustomerMessageService messages;
    private final ShopRepository shops;
    private final AuditLog auditLog;

    CustomerExportReader(
            CustomerRepository customers,
            CustomerExportRepository rows,
            WorkLines lines,
            AppointmentService appointments,
            CustomerMessageService messages,
            ShopRepository shops,
            AuditLog auditLog) {
        this.customers = customers;
        this.rows = rows;
        this.lines = lines;
        this.appointments = appointments;
        this.messages = messages;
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
                all(rows.findAttachments(customerId, ONE_TOO_MANY)),
                all(appointments.findOfCustomer(customerId, ONE_TOO_MANY)),
                all(messages.findOfCustomer(customerId, ONE_TOO_MANY)));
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
        return lines.addTo(rows.readWork(customerId, ids));
    }

    @Transactional(readOnly = true)
    List<ExportedAttachmentResponse> readAttachments(UUID customerId, List<UUID> ids) {
        return rows.readAttachments(customerId, ids);
    }

    List<AppointmentResponse> readAppointments(SignedInUser me, List<UUID> ids) {
        return appointments.read(me.shopId(), ids);
    }

    List<CustomerMessageResponse> readMessages(List<UUID> ids) {
        return messages.read(ids);
    }

    private static List<UUID> all(List<UUID> found) {
        if (found.size() > MOST_ROWS) {
            throw new ApiException(ErrorCode.EXPORT_TOO_LARGE);
        }
        return found;
    }
}
