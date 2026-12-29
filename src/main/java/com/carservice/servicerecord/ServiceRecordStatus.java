package com.carservice.servicerecord;

/** How far a job is. Any may follow any other, but only an owner may touch what has been invoiced. */
enum ServiceRecordStatus {
    DRAFT,
    IN_PROGRESS,
    DONE,
    INVOICED
}
