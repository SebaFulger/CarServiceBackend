package com.carservice.common.web;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.signIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiClient.Call;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestAdmins;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** What a script may read that runs in the page of an app, and in any other page (ADR 0015). */
@IntegrationTest
class AppOriginIT {

    private static final String[] APPS = {"capacitor://localhost", "https://localhost"};

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestAdmins admins;

    @ParameterizedTest
    @ValueSource(strings = {"capacitor://localhost", "https://localhost"})
    void letsAnAppReadEveryAnswerWhoeverGivesIt(String origin) {
        Session owner = shops.registerOwner();
        String locked = Bodies.newEmail();
        for (int i = 0; i < 5; i++) {
            api.post("/auth/mobile/login").json(signIn(locked, "gresit")).send().expect(401);
        }
        Map<String, Object> car = newVehicle();
        api.post("/vehicles").as(owner).json(car).send().expect(201);

        assertReadable(origin, api.get("/shop").as(owner)).expect(200);
        assertReadable(origin, api.get("/shop")).expectError(401, "UNAUTHENTICATED");
        assertReadable(origin, api.get("/vehicles/%20").as(owner)).expect(400);
        assertReadable(origin, api.get("//shop")).expectError(400, "MALFORMED_REQUEST");
        assertReadable(origin, api.get("/nothing-here").as(owner)).expectError(404, "NOT_FOUND");
        assertReadable(origin, api.post("/vehicles").as(owner).json(car)).expect(409);
        assertReadable(origin, api.post("/auth/mobile/login").json(signIn("a".repeat(70_000), "x")))
                .expectError(413, "PAYLOAD_TOO_LARGE");
        assertReadable(origin, api.get("/shop").header("X-Client-Version", "ios/0.9.0"))
                .expectError(426, "CLIENT_TOO_OLD");
        String tag = api.get("/offline-copy").as(owner).send().header("ETag");
        // Without expect(): Spring leaves the headers about caching out of a 304.
        assertThat(assertReadable(origin, api.get("/offline-copy").as(owner).header("If-None-Match", tag))
                        .status())
                .isEqualTo(304);
        assertThat(assertReadable(origin, api.post("/auth/mobile/login").json(signIn(locked, "gresit")))
                        .expectError(429, "TOO_MANY_ATTEMPTS")
                        .header("Retry-After"))
                .isNotNull();
    }

    /** Written out, because the browser asks for these before it sends anything. */
    @ParameterizedTest
    @ValueSource(strings = {"capacitor://localhost", "https://localhost"})
    void answersTheQuestionBeforeEachKindOfRequestWithoutASession(String origin) {
        for (String method : List.of("GET", "POST", "PUT", "DELETE")) {
            ApiResponse answer = question("/service-records", origin, method)
                    .header(
                            "Access-Control-Request-Headers",
                            "authorization,content-type,idempotency-key,if-none-match,x-client-version")
                    .send()
                    .expect(200);

            assertThat(answer.header("Access-Control-Allow-Origin")).isEqualTo(origin);
            assertThat(answer.header("Access-Control-Allow-Methods")).contains(method);
            assertThat(answer.header("Access-Control-Allow-Headers")
                            .toLowerCase()
                            .split(", *"))
                    .containsExactlyInAnyOrder(
                            "authorization", "content-type", "idempotency-key", "if-none-match", "x-client-version");
            assertThat(answer.header("Access-Control-Max-Age")).isEqualTo("7200");
            assertThat(answer.headers().map()).doesNotContainKey("access-control-allow-credentials");
        }
        // nginx passes this one on instead of asking who sends a file.
        question("/uploads/attachments", origin, "POST").send().expect(200);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://carservice.test",
                "https://evil.test",
                "http://localhost",
                "https://localhost:8443",
                "https://localhost:443",
                "https://localhost.",
                "https://LOCALHOST",
                "https://localhost, https://evil.test",
                "https://localhost.evil.test",
                "capacitor://evil.test",
                "null"
            })
    void changesNothingForAnyOtherOrigin(String origin) {
        Session owner = shops.registerOwner();

        assertUnreadable(api.get("/shop").as(owner).header("Origin", origin)).expect(200);
        assertUnreadable(
                        api.post("/vehicles").as(owner).header("Origin", origin).json(newVehicle()))
                .expect(201);
        assertUnreadable(api.get("/shop").header("Origin", origin)).expectError(401, "UNAUTHENTICATED");
        assertUnreadable(question("/shop", origin, "GET")).expectError(401, "UNAUTHENTICATED");
    }

    @Test
    void keepsThePlatformAreaAndTheRestOfTheServerToThemselves() {
        for (String origin : APPS) {
            assertUnreadable(api.get("/admin/shops")
                            .header("Authorization", "Bearer " + admins.signIn())
                            .header("Origin", origin))
                    .expect(200);
            // The same page, and not what a comparison with the address would find.
            assertUnreadable(api.get("/%61dmin/shops")
                            .header("Authorization", "Bearer " + admins.signIn())
                            .header("Origin", origin))
                    .expect(200);
            assertUnreadable(question("/admin/shops", origin, "GET")).expectError(401, "UNAUTHENTICATED");
            assertUnreadable(api.outsideTheApi("GET", "/error").header("Origin", origin))
                    .expectError(401, "UNAUTHENTICATED");
        }
    }

    private Call question(String path, String origin, String method) {
        return api.call("OPTIONS", path).header("Origin", origin).header("Access-Control-Request-Method", method);
    }

    private static ApiResponse assertReadable(String origin, Call request) {
        ApiResponse answer = request.header("Origin", origin).send();
        assertThat(answer.headers().allValues("Access-Control-Allow-Origin"))
                .as(answer.request())
                .containsExactly(origin);
        assertThat(answer.header("Access-Control-Expose-Headers").split(", *"))
                .containsExactlyInAnyOrder("Date", "ETag", "Retry-After", "X-Request-Id");
        assertThat(answer.header("Vary")).contains("Origin");
        assertThat(answer.headers().map()).doesNotContainKey("access-control-allow-credentials");
        return answer;
    }

    private static ApiResponse assertUnreadable(Call request) {
        ApiResponse answer = request.send();
        assertThat(answer.headers().map().keySet())
                .as(answer.request())
                .noneMatch(name -> name.toLowerCase().startsWith("access-control-"));
        return answer;
    }
}
