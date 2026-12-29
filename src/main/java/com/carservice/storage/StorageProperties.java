package com.carservice.storage;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * The storage, anything that speaks S3. Without an address there is none, and uploads are off.
 *
 * @param endpoint as the API reaches it
 * @param publicEndpoint as a browser reaches it, if that is another address
 * @param timeout for storing or deleting one file, all tries together
 * @param addressLifetime how long whoever has the address of a file can open it
 * @param unsavedAfter when a stored file that nothing has saved is deleted
 * @param deletedAfter how long a deleted file stays, for a backup that still names it
 * @param waitingPerShop how much may wait for that in one shop. Beyond it nobody there can upload
 */
@Validated
@ConfigurationProperties("app.storage")
record StorageProperties(
        @Nullable String endpoint,
        @Nullable String publicEndpoint,
        @Nullable String region,
        @Nullable String bucket,
        @Nullable String accessKey,
        @Nullable String secretKey,
        @NotNull Duration timeout,
        @NotNull Duration addressLifetime,
        @NotNull Duration unsavedAfter,
        @NotNull Duration deletedAfter,
        @NotNull DataSize waitingPerShop) {

    boolean isConfigured() {
        return StringUtils.hasText(endpoint);
    }

    // On a derived value, because Spring Boot prints the rejected one when it refuses to start.
    @AssertTrue(
            message = "Set all of APP_STORAGE_ENDPOINT, _REGION, _BUCKET, _ACCESS_KEY and _SECRET_KEY or none,"
                    + " see README.md")
    boolean isCompleteOrAbsent() {
        long set = Stream.of(endpoint, region, bucket, accessKey, secretKey)
                .filter(StringUtils::hasText)
                .count();
        return set == 0 || set == 5;
    }

    URI endpointForBrowsers() {
        return URI.create(StringUtils.hasText(publicEndpoint) ? publicEndpoint : endpoint);
    }

    @Override
    public String toString() {
        return "StorageProperties[endpoint=" + endpoint + ", bucket=" + bucket + "]";
    }
}
