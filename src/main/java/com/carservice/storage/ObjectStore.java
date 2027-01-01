package com.carservice.storage;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** The bucket. Nobody else writes to it. Only used if there is one, see {@link StorageProperties#isConfigured}. */
@Component
class ObjectStore {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

    private final StorageProperties settings;
    private final S3Client client;
    private final S3Presigner signer;

    ObjectStore(StorageProperties settings) {
        this.settings = settings;
        this.client = settings.isConfigured() ? client(settings) : null;
        this.signer = settings.isConfigured() ? signer(settings) : null;
    }

    void put(String key, Supplier<InputStream> file, int size, FileType type) throws Exception {
        var content = RequestBody.fromContentProvider(file::get, size, type.contentType());
        TimeLimit.within(
                settings.timeout(),
                () -> client.putObject(
                        object -> object.bucket(settings.bucket()).key(key).contentType(type.contentType()), content));
    }

    /** Succeeds if there is no such object. */
    void delete(String key) throws Exception {
        TimeLimit.within(
                settings.timeout(),
                () -> client.deleteObject(
                        object -> object.bucket(settings.bucket()).key(key)));
    }

    /** @throws IOException also if there is more than allowed */
    byte[] get(String key, int maxBytes, Duration limit) throws Exception {
        return TimeLimit.within(limit, () -> {
            try (var content =
                    client.getObject(object -> object.bucket(settings.bucket()).key(key))) {
                byte[] file = content.readNBytes(maxBytes + 1);
                if (file.length > maxBytes) {
                    content.abort();
                    throw new IOException("The object is larger than " + maxBytes + " bytes");
                }
                return file;
            }
        });
    }

    /** Signed for this key alone. Asks nobody, so it also works while the storage is down. */
    String addressOf(String key) {
        return signer.presignGetObject(address -> address.signatureDuration(settings.addressLifetime())
                        .getObjectRequest(
                                object -> object.bucket(settings.bucket()).key(key)))
                .url()
                .toString();
    }

    /** With the bucket in the path and without the newest checksums, because not every storage knows the other ways. */
    private static S3Client client(StorageProperties settings) {
        return S3Client.builder()
                .endpointOverride(URI.create(settings.endpoint()))
                .region(Region.of(settings.region()))
                .credentialsProvider(credentials(settings))
                .forcePathStyle(true)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(CONNECT_TIMEOUT)
                        .socketTimeout(settings.timeout()))
                .build();
    }

    private static S3Presigner signer(StorageProperties settings) {
        return S3Presigner.builder()
                .endpointOverride(settings.endpointForBrowsers())
                .region(Region.of(settings.region()))
                .credentialsProvider(credentials(settings))
                .serviceConfiguration(
                        S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    private static StaticCredentialsProvider credentials(StorageProperties settings) {
        return StaticCredentialsProvider.create(AwsBasicCredentials.create(settings.accessKey(), settings.secretKey()));
    }
}
