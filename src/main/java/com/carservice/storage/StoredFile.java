package com.carservice.storage;

import java.time.Instant;
import java.util.UUID;

/**
 * A file in the storage that nothing names yet, so it will be deleted unless {@link FileStorage#keep} is called.
 *
 * @param id for the row that names it, if that row is only about this file
 */
public record StoredFile(UUID id, String key, Instant deletedAt) {}
