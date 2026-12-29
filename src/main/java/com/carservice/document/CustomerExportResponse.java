package com.carservice.document;

import com.carservice.customer.CustomerResponse;
import com.carservice.servicerecord.ServiceRecordResponse;
import com.carservice.vehicle.VehicleResponse;
import java.time.Instant;
import java.util.List;

/**
 * Everything the shop has stored about a customer. It is made to be handed to them, so work on a vehicle of theirs names
 * who brought it in only if that was them, and not who had the vehicle before.
 */
record CustomerExportResponse(
        Instant exportedAt,
        String shopName,
        CustomerResponse customer,
        List<VehicleResponse> vehicles,
        List<ServiceRecordResponse> serviceRecords,
        List<ExportedAttachmentResponse> attachments) {}
