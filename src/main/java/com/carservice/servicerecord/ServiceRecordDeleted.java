package com.carservice.servicerecord;

import java.util.UUID;

/** Published while the record is locked. Its files have to go with it. */
public record ServiceRecordDeleted(UUID shopId, UUID serviceRecordId) {}
