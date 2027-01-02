package com.carservice.push;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Talks to Apple and Google. No answer is an answer too: whoever does not get a message sees the job in the list. */
final class PushHttp {

    private static final Logger log = LoggerFactory.getLogger(PushHttp.class);

    record Answer(int status, JsonNode body) {}

    private final HttpClient http;
    private final JsonMapper json;
    private final Duration timeout;

    PushHttp(JsonMapper json, Duration timeout) {
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
        this.json = json;
        this.timeout = timeout;
    }

    /** Empty if there was none, or none that can be read. */
    Optional<Answer> send(HttpRequest.Builder request) {
        try {
            HttpResponse<byte[]> response = http.send(request.timeout(timeout).build(), BodyHandlers.ofByteArray());
            return Optional.of(new Answer(response.statusCode(), json.readTree(response.body())));
        } catch (IOException | JacksonException e) {
            // Not the exception itself: its message can have the address, and with it the one of a phone.
            log.warn("No answer to a message for a phone, {}", e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return Optional.empty();
    }
}
