package com.carservice.offline;

import java.util.List;
import java.util.UUID;

/** What a copy will have, and in which order. */
record OfflineCopyStart(
        boolean complete,
        List<UUID> vehicles,
        List<UUID> serviceRecords,
        List<UUID> jobTemplates,
        List<UUID> appointments) {}
