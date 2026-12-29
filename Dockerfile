FROM eclipse-temurin:21-jdk-alpine@sha256:c07bb82e004a166b5d3d63b84ad70e2e822f228505e2e0c0b8dfdc2890d22f13 AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
# The tests run before the image is built, not in here.
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp package -Dmaven.test.skip=true \
    && cp target/carservice-api-*.jar carservice-api.jar \
    && java -Djarmode=tools -jar carservice-api.jar extract --layers --destination layers

FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70
RUN apk upgrade --no-cache \
    && addgroup -S -g 10001 app \
    && adduser -S -u 10001 -G app app
WORKDIR /app
# From what changes least to what changes most, so that a new release is a small download.
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
USER 10001
ENV LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash
EXPOSE 8080 8081
HEALTHCHECK --interval=10s --timeout=3s --start-period=120s --start-interval=2s \
    CMD wget -q -O /dev/null http://127.0.0.1:8081/actuator/health/readiness
# The rest of the memory is for threads, classes, buffers and the uploads in /tmp. With 60 percent, twelve uploads and a full
# heap took all of it. Without memory it stops, and Docker starts it again.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+ExitOnOutOfMemoryError", "-jar", "carservice-api.jar"]
