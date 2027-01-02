package com.carservice.sms;

import com.carservice.common.Delivery;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

/**
 * SMSAPI, see section 1 of https://www.smsapi.com/docs. Whatever is not a clear yes or no counts as no answer, because a
 * message that may have left must not leave again (ADR 0025).
 *
 * <p>Nothing of an answer is logged but its status and the number of its error: the rest quotes the phone.
 */
class SmsApi implements SmsGateway {

    private static final Logger log = LoggerFactory.getLogger(SmsApi.class);

    /** A real one has some hundred bytes. */
    static final int LONGEST_ANSWER = 64 * 1024;

    private static final int NUMBER_IS_WRONG = 13;
    private static final int TAKEN_BEFORE = 53;
    private static final int BLOCKED = 57;
    private static final int OPTED_OUT = 59;
    private static final int BROKEN = 201;
    private static final int BROKEN_TOO = 999;

    private record Parameter(String name, String value) {}

    private final SmsProperties settings;
    private final JsonMapper json;
    private final HttpClient http;

    SmsApi(SmsProperties settings, JsonMapper json) {
        this.settings = settings;
        this.json = json;
        // A redirect would hand the number to whoever is named in it.
        this.http = HttpClient.newBuilder()
                .connectTimeout(settings.connectTimeout())
                .followRedirects(Redirect.NEVER)
                .build();
    }

    @Override
    public Delivery send(UUID id, String number, String text) {
        String digits = number.substring(1);
        var request = HttpRequest.newBuilder(settings.url().resolve("/sms.do"))
                .header("Authorization", "Bearer " + settings.token())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(BodyPublishers.ofString(form(id, digits, text)))
                .build();
        CompletableFuture<HttpResponse<byte[]>> answer =
                http.sendAsync(request, head -> new LimitedBody(LONGEST_ANSWER));
        try {
            // The timeout of a request ends with the headers, so a body that stops in the middle would hold us for
            // ever.
            HttpResponse<byte[]> response = answer.get(settings.timeout().toMillis(), TimeUnit.MILLISECONDS);
            return read(response.statusCode(), parse(response.body()), digits);
        } catch (ExecutionException e) {
            return afterFailure(e.getCause());
        } catch (TimeoutException e) {
            answer.cancel(true);
            return afterFailure(e);
        } catch (InterruptedException e) {
            answer.cancel(true);
            Thread.currentThread().interrupt();
            return Delivery.NO_ANSWER;
        }
    }

    private String form(UUID id, String digits, String text) {
        return List.of(
                        new Parameter("to", digits),
                        new Parameter("from", settings.sender()),
                        new Parameter("message", text),
                        new Parameter("format", "json"),
                        new Parameter("encoding", "utf-8"),
                        new Parameter("max_parts", "2"),
                        new Parameter("nounicode", "1"),
                        new Parameter("check_idx", "1"),
                        // Only letters and digits are allowed there.
                        new Parameter("idx", id.toString().replace("-", "")))
                .stream()
                .map(each -> each.name() + "=" + URLEncoder.encode(each.value(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private JsonNode parse(byte[] body) {
        try {
            return json.readTree(body);
        } catch (JacksonException e) {
            return MissingNode.getInstance();
        }
    }

    private static Delivery read(int status, JsonNode answer, String digits) {
        JsonNode entry = answer.path("list").size() == 1 ? answer.path("list").get(0) : MissingNode.getInstance();
        JsonNode error = answer.path("error").isInt() ? answer.path("error") : entry.path("error");
        if (error.isInt()) {
            log.warn("SMSAPI did not take an SMS: error {}", error.asInt());
            return afterError(error.asInt(), answer, digits);
        }
        if (!entry.path("id").asString("").isEmpty() && !entry.hasNonNull("error")) {
            return Delivery.ACCEPTED;
        }
        log.warn("SMSAPI said neither yes nor no to an SMS: status {}", status);
        return status >= 400 && status < 500 ? Delivery.REFUSED_FOR_NOW : Delivery.NO_ANSWER;
    }

    private static Delivery afterError(int error, JsonNode answer, String digits) {
        return switch (error) {
            case TAKEN_BEFORE -> Delivery.ACCEPTED;
            case BLOCKED, OPTED_OUT -> Delivery.REFUSED_FOR_GOOD;
            case NUMBER_IS_WRONG ->
                isAmongTheInvalid(answer, digits) ? Delivery.REFUSED_FOR_GOOD : Delivery.REFUSED_FOR_NOW;
            case BROKEN, BROKEN_TOO -> Delivery.NO_ANSWER;
            default -> Delivery.REFUSED_FOR_NOW;
        };
    }

    private static boolean isAmongTheInvalid(JsonNode answer, String digits) {
        for (JsonNode invalid : answer.path("invalid_numbers")) {
            for (String name : List.of("number", "submitted_number")) {
                if (invalid.path(name).asString("").equals(digits)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Before there is a connection nothing can have left. Later nobody knows. */
    private static Delivery afterFailure(Throwable failure) {
        // Not the exception itself: its message can have the address.
        log.warn("No answer from SMSAPI: {}", failure.getClass().getSimpleName());
        boolean nothingHasLeft = failure instanceof ConnectException || failure instanceof HttpConnectTimeoutException;
        return nothingHasLeft ? Delivery.REFUSED_FOR_NOW : Delivery.NO_ANSWER;
    }
}
