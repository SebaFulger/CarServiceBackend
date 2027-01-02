package com.carservice.storage;

import com.carservice.common.Ids;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.feature.Uploads;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;

/**
 * The files of all shops (ADR 0008). A key is made here or comes from a row that the tenant filter let through, never
 * from a request. It says nothing about anyone, and an address made from it opens that one file for a few minutes.
 */
@Component
public class FileStorage implements Uploads {

    private static final Logger log = LoggerFactory.getLogger(FileStorage.class);

    private final ObjectStore objects;
    private final VirusScanner scanner;
    private final ScheduledDeletions deletions;
    private final StorageProperties settings;
    private final FeatureSwitches switches;

    FileStorage(
            ObjectStore objects,
            VirusScanner scanner,
            ScheduledDeletions deletions,
            StorageProperties settings,
            FeatureSwitches switches) {
        this.objects = objects;
        this.scanner = scanner;
        this.deletions = deletions;
        this.settings = settings;
        this.switches = switches;
        if (!isSetUp()) {
            log.warn("Uploads are off. They need APP_STORAGE_ENDPOINT and APP_SCANNER, see README.md");
        }
    }

    private boolean isSetUp() {
        return settings.isConfigured() && scanner.isConfigured();
    }

    @Override
    public boolean areOpen() {
        return isSetUp() && switches.isOn(Feature.UPLOADS);
    }

    /**
     * @throws ApiException with UPLOADS_UNAVAILABLE without a storage, if nobody has decided about the scanner, or while a
     *     platform admin has switched uploads off
     */
    public void requireOpen() {
        if (!areOpen()) {
            throw new ApiException(ErrorCode.UPLOADS_UNAVAILABLE);
        }
    }

    /**
     * Asks whether the shop has room and whether the file is clean, for a file that is not stored as it is. Never inside
     * a transaction, for the same reason as {@link #store}.
     *
     * @throws ApiException with STORAGE_FULL, FILE_NOT_ACCEPTED or UPLOADS_UNAVAILABLE
     */
    @Transactional(propagation = Propagation.NEVER)
    public void requireAcceptable(UUID shopId, SentFile file) {
        requireOpen();
        requireRoomForDeletedOnes(shopId, file.size());
        scanner.requireClean(file);
    }

    /**
     * Scans a file and then stores it. Never inside a transaction, which would hold a connection and its locks while
     * others answer.
     *
     * @throws ApiException with STORAGE_FULL, FILE_NOT_ACCEPTED or UPLOADS_UNAVAILABLE
     */
    @Transactional(propagation = Propagation.NEVER)
    public StoredFile store(UUID shopId, SentFile file, FileType type) {
        requireAcceptable(shopId, file);
        return put(shopId, file::open, file.size(), type);
    }

    /**
     * Stores what the API has made itself, without a scan. Never what somebody sent. Not inside a transaction either.
     *
     * @throws ApiException with UPLOADS_UNAVAILABLE
     */
    @Transactional(propagation = Propagation.NEVER)
    public StoredFile storeOwn(UUID shopId, byte[] content, FileType type) {
        return put(shopId, () -> new ByteArrayInputStream(content), content.length, type);
    }

    /** Schedules the deletion first, so nothing is left behind wherever this breaks off. */
    private StoredFile put(UUID shopId, Supplier<InputStream> content, int size, FileType type) {
        UUID id = Ids.next();
        String key = keyOf(shopId, id);
        Instant deletedAt =
                deletions.schedule(List.of(new DiscardedFile(key, shopId, null, size)), settings.unsavedAfter());
        try {
            objects.put(key, content, size, type);
        } catch (Exception e) {
            log.warn("The storage did not take a file: {}", e.toString());
            throw new ApiException(ErrorCode.UPLOADS_UNAVAILABLE);
        }
        return new StoredFile(id, key, deletedAt);
    }

    /** Deleted files stay for a month, so whoever uploads and deletes in a loop would fill the storage. */
    private void requireRoomForDeletedOnes(UUID shopId, int sizeBytes) {
        if (deletions.sumWaiting(shopId) + sizeBytes > settings.waitingPerShop().toBytes()) {
            throw new ApiException(ErrorCode.STORAGE_FULL);
        }
    }

    /**
     * Part of the transaction that saves the row which names the file.
     *
     * @throws ApiException with UPLOADS_UNAVAILABLE if that took so long that the file is being deleted
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void keep(StoredFile file) {
        if (!deletions.cancel(file.key(), file.deletedAt())) {
            throw new ApiException(ErrorCode.UPLOADS_UNAVAILABLE);
        }
    }

    /** Part of the transaction that deletes the rows. The files stay as long as a backup may still name them. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteLater(Collection<DiscardedFile> files) {
        deletions.schedule(files, settings.deletedAfter());
    }

    /** The same for all files of a vehicle, and their rows with them. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteAllOfVehicleLater(UUID shopId, UUID vehicleId) {
        deletions.replaceAttachmentsOfVehicle(shopId, vehicleId, settings.deletedAfter());
    }

    /** The same for all files of a job, and their rows with them. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteAllOfRecordLater(UUID shopId, UUID serviceRecordId) {
        deletions.replaceAttachmentsOfRecord(shopId, serviceRecordId, settings.deletedAfter());
    }

    /**
     * For what the API itself opens and can do without. Not inside a transaction, for the same reason as {@link #store}.
     *
     * @return empty if there is no storage, or if it does not have the file, or not within this time
     */
    @Transactional(propagation = Propagation.NEVER)
    public Optional<byte[]> read(String key, DataSize maxSize, Duration limit) {
        if (!settings.isConfigured()) {
            return Optional.empty();
        }
        try {
            return Optional.of(objects.get(key, Math.toIntExact(maxSize.toBytes()), limit));
        } catch (Exception e) {
            log.warn("The storage did not give a file: {}", e.toString());
            return Optional.empty();
        }
    }

    /** Empty without a storage. */
    public Optional<String> addressOf(String key) {
        return settings.isConfigured() ? Optional.of(objects.addressOf(key)) : Optional.empty();
    }

    /** For a row that has the id of its {@link StoredFile}. */
    public static String keyOf(UUID shopId, UUID id) {
        return shopId + "/" + id;
    }
}
