package com.carservice.servicerecord;

import java.util.UUID;

/** Published when work that is not finished yet is given to someone by somebody else. */
public record WorkAssigned(UUID shopId, UUID serviceRecordId, UUID mechanicId) {}
