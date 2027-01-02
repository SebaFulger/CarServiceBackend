package com.carservice.storage;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes objects that nothing names: files that were deleted, and those whose upload broke off halfway. */
@Component
class DeletionJob {

    private static final Logger log = LoggerFactory.getLogger(DeletionJob.class);

    private final ScheduledDeletions deletions;
    private final ObjectStore objects;
    private final StorageProperties settings;

    DeletionJob(ScheduledDeletions deletions, ObjectStore objects, StorageProperties settings) {
        this.deletions = deletions;
        this.objects = objects;
        this.settings = settings;
    }

    /** Without a storage everything stays scheduled until there is one again. */
    @Scheduled(cron = "${app.storage.cleanup-cron}")
    void deleteDue() {
        if (settings.isConfigured()) {
            deleteAll(deletions.takeDue());
        }
    }

    private void deleteAll(List<String> keys) {
        for (String key : keys) {
            try {
                objects.delete(key);
                deletions.close(key);
            } catch (Exception e) {
                log.warn("The storage did not delete {}, trying again later: {}", key, e.toString());
            }
        }
    }
}
