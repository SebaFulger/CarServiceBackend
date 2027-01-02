package com.carservice.support;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Object;

/** The storage that all integration tests of a run share, the same as in compose.yaml. */
public final class SharedStorage {

    private static final int PORT = 7070;
    private static final String BUCKET = "carservice";
    private static final String ACCESS_KEY = "carservice";
    private static final String SECRET_KEY = "carservice-local";
    private static final GenericContainer<?> SERVER = new GenericContainer<>("versity/versitygw:v1.12.0")
            .withCreateContainerCmdModifier(container ->
                    container.withEntrypoint("sh", "-c", "mkdir -p /data/" + BUCKET + " && exec versitygw posix /data"))
            .withEnv(Map.of(
                    "ROOT_ACCESS_KEY", ACCESS_KEY,
                    "ROOT_SECRET_KEY", SECRET_KEY,
                    "VGW_HEALTH", "/health"))
            .withExposedPorts(PORT)
            .waitingFor(Wait.forHttp("/health"));

    private static final S3Client CLIENT;

    static {
        SERVER.start();
        CLIENT = S3Client.builder()
                .endpointOverride(URI.create(endpoint()))
                .region(Region.US_EAST_1)
                .credentialsProvider(
                        StaticCredentialsProvider.create(AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY)))
                .forcePathStyle(true)
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
    }

    private SharedStorage() {}

    /** By their names under app.storage. */
    public static Map<String, String> settings() {
        return Map.of(
                "endpoint",
                endpoint(),
                "region",
                "us-east-1",
                "bucket",
                BUCKET,
                "access-key",
                ACCESS_KEY,
                "secret-key",
                SECRET_KEY);
    }

    private static String endpoint() {
        return "http://localhost:" + SERVER.getMappedPort(PORT);
    }

    /** The keys of everything a shop has in there. */
    public static List<String> objectsOf(UUID shop) {
        return CLIENT.listObjectsV2(list -> list.bucket(BUCKET).prefix(shop + "/")).contents().stream()
                .map(S3Object::key)
                .toList();
    }

    /** It takes connections and says nothing, like a server that hangs. */
    public static void whileSilent(Runnable work) {
        var docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(SERVER.getContainerId()).exec();
        try {
            work.run();
        } finally {
            docker.unpauseContainerCmd(SERVER.getContainerId()).exec();
        }
    }
}
