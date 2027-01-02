package com.carservice.document;

import com.carservice.appointment.AppointmentResponse;
import com.carservice.common.stream.Parts;
import com.carservice.customer.CustomerResponse;
import com.carservice.message.CustomerMessageResponse;
import com.carservice.servicerecord.ServiceRecordResponse;
import com.carservice.vehicle.VehicleResponse;
import java.time.Instant;
import java.util.Collection;

/**
 * Everything the shop has stored about a customer. It is made to be handed to them, so work on a vehicle of theirs names
 * who brought it in only if that was them, and not who had the vehicle before.
 *
 * <p>The collections are {@link Parts}: they are read while this is written.
 */
record CustomerExportResponse(
        Instant exportedAt,
        String shopName,
        CustomerResponse customer,
        Collection<VehicleResponse> vehicles,
        Collection<ServiceRecordResponse> serviceRecords,
        Collection<ExportedAttachmentResponse> attachments,
        Collection<AppointmentResponse> appointments,
        Collection<CustomerMessageResponse> messages) {}
