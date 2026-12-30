package com.carservice.erasure;

import org.jspecify.annotations.Nullable;

/**
 * What the shop can still see of a customer and would lose with them.
 *
 * @param refusal null if the customer could be erased now
 */
public record CustomerErasureResponse(
        int vehicles,
        int serviceRecords,
        int attachments,
        @Nullable ErasureRefusal refusal) {

    static CustomerErasureResponse from(ErasureSize size, @Nullable ErasureRefusal refusal) {
        return new CustomerErasureResponse(size.vehicles(), size.serviceRecords(), size.attachments(), refusal);
    }
}
