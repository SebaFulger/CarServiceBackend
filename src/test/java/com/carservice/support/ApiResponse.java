package com.carservice.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.StreamSupport;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** @param request the method and path it answers, for the message of a failure */
public record ApiResponse(String request, int status, HttpHeaders headers, String text) {

    private static final JsonMapper JSON = new JsonMapper();

    static ApiResponse of(HttpResponse<String> response) {
        String request =
                response.request().method() + " " + response.request().uri().getPath();
        return new ApiResponse(request, response.statusCode(), response.headers(), response.body());
    }

    public JsonNode json() {
        return JSON.readTree(text);
    }

    public String header(String name) {
        return headers.firstValue(name).orElse(null);
    }

    /** The whole Set-Cookie line, with its attributes. */
    public Optional<String> setCookie(String name) {
        return headers.allValues("Set-Cookie").stream()
                .filter(line -> line.startsWith(name + "="))
                .findFirst();
    }

    /** The value of a cookie this response sets. */
    public String cookie(String name) {
        String line = setCookie(name).orElseThrow(() -> new AssertionError("The response sets no cookie " + name));
        return line.substring(name.length() + 1, line.indexOf(';'));
    }

    /** The text values of one property over the items of a page, in the order they were sent. */
    public List<String> items(String property) {
        return StreamSupport.stream(json().get("items").spliterator(), false)
                .map(item -> item.get(property).stringValue())
                .toList();
    }

    public UUID id() {
        return UUID.fromString(json().get("id").stringValue());
    }

    /** For comparing two refusals, whose request ids always differ. */
    public String textWithoutRequestId() {
        return text.replaceAll("\"requestId\":\"[^\"]+\"", "");
    }

    public ApiResponse expect(int expectedStatus) {
        assertThat(status).as("%s gave %s", request, text).isEqualTo(expectedStatus);
        return this;
    }

    /**
     * Checks a refusal and everything the contract promises for all of them.
     *
     * @param fieldErrors each as "field CODE", in alphabetical order of the fields
     */
    public ApiResponse expectError(int expectedStatus, String code, String... fieldErrors) {
        expect(expectedStatus);
        assertThat(header("Content-Type")).isEqualTo("application/json");
        JsonNode body = json();
        assertThat(body.propertyNames())
                .containsExactlyInAnyOrder("status", "code", "message", "fieldErrors", "requestId");
        assertThat(body.get("status").intValue()).isEqualTo(expectedStatus);
        assertThat(body.get("code").stringValue()).as(request).isEqualTo(code);
        assertThat(body.get("message").stringValue()).isNotBlank();
        assertThat(body.get("requestId").stringValue()).isNotBlank().isEqualTo(header("X-Request-Id"));
        assertThat(fieldErrorsIn(body)).isEqualTo(List.of(fieldErrors));
        return this;
    }

    private static List<String> fieldErrorsIn(JsonNode body) {
        return StreamSupport.stream(body.get("fieldErrors").spliterator(), false)
                .map(error -> error.get("field").stringValue() + " "
                        + error.get("code").stringValue())
                .toList();
    }
}
