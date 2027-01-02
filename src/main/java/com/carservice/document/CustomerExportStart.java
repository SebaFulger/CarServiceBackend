package com.carservice.document;

import com.carservice.customer.CustomerResponse;
import java.util.List;
import java.util.UUID;

/**
 * What an export of a customer will have, and in which order, as {@link ExportStart} for the CSV files.
 */
record CustomerExportStart(
        String shopName,
        CustomerResponse customer,
        List<UUID> vehicles,
        List<UUID> serviceRecords,
        List<UUID> attachments,
        List<UUID> appointments,
        List<UUID> messages) {}
