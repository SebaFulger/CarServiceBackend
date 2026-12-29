package com.carservice.servicerecord;

/** How far a job is. Any may follow any other, but only an owner may touch what has been invoiced. */
public enum ServiceRecordStatus {
    DRAFT,
    IN_PROGRESS,
    DONE,
    INVOICED;

    /** What a customer may take for the final word. */
    public boolean isFinished() {
        return this == DONE || this == INVOICED;
    }
}
