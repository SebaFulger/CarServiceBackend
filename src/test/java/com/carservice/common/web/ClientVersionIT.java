package com.carservice.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiClient.Call;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.RegisteredEndpoints;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** What an app is told that is too old (ADR 0020). The oldest that may come in is 1.0.0. */
@IntegrationTest
class ClientVersionIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RegisteredEndpoints endpoints;

    /** Nobody is signed in here, so a session that is looked at first would be a 401. */
    @ParameterizedTest
    @ValueSource(strings = {"ios/0.9.0", "android/0.99.99", "ios/1.0", "x", "1.0.0", "web/1.0.0", "iOS/1.0.0", ""})
    void refusesAnAppThatIsTooOldOrDoesNotSayWhatItIsOnEveryEndpoint(String version) {
        for (String endpoint : endpoints.names()) {
            String[] parts = endpoint.replaceAll("\\{\\w+}", UUID.randomUUID().toString())
                    .split(" ");
            ApiResponse answer = api.call(parts[0], parts[1])
                    .header("X-Client-Version", version)
                    .send();

            if (endpoint.equals("POST /auth/mobile/logout")) {
                answer.expectError(400, "MALFORMED_REQUEST");
            } else {
                answer.expectError(426, "CLIENT_TOO_OLD");
            }
        }
    }

    /** Nor does it count as a wrong password. */
    @Test
    void doesNothingForAnAppThatIsTooOldWhoeverIsSignedIn() {
        Session owner = shops.registerOwner();
        String car = shops.addVehicle(owner).toString();
        List<String> before = rows.of(owner.shopId());

        for (Call request : List.of(
                api.post("/vehicles").as(owner).json(Bodies.newVehicle()),
                api.post("/uploads/attachments?fileName=a.jpg&vehicleId=" + car)
                        .as(owner)
                        .file("image/jpeg", TestFiles.jpeg()),
                api.put("/uploads/logo").as(owner).file("image/png", TestFiles.png()),
                api.post("/auth/mobile/login").json(Bodies.signIn("a".repeat(70_000), "x")))) {
            request.header("X-Client-Version", "android/0.9.0").send().expectError(426, "CLIENT_TOO_OLD");
        }
        for (int i = 0; i < 5; i++) {
            api.post("/auth/mobile/login")
                    .header("X-Client-Version", "android/0.9.0")
                    .json(Bodies.signIn(owner.email(), "gresit"))
                    .send()
                    .expectError(426, "CLIENT_TOO_OLD");
        }

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        shops.signInOnMobile(owner.email(), owner.password());
    }

    @Test
    void signsOutWhateverTheVersion() {
        Session owner = shops.registerOwner();
        Session phone = shops.signInOnMobile(owner.email(), owner.password());

        api.post("/auth/mobile/logout")
                .header("X-Client-Version", "ios/0.1.0")
                .json(Bodies.refresh(phone.refreshToken()))
                .send()
                .expect(204);

        api.get("/shop").as(phone).send().expectError(401, "UNAUTHENTICATED");
    }

    /** Like nginx, this client sends all of the file before it looks at the answer. */
    @Test
    void refusesALargeUploadInAWayThatTheAppCanRead() {
        int size = 10 * 1024 * 1024;

        String answer = api.sendRaw("""
                POST /api/v1/uploads/attachments?fileName=fata.jpg HTTP/1.1
                Host: localhost
                Connection: close
                X-Client-Version: android/0.9.0
                Content-Type: image/jpeg
                Content-Length: %d

                """.formatted(size) + "x".repeat(size - "\r\n\r\n".length()));

        assertThat(answer).startsWith("HTTP/1.1 426").contains("\"code\":\"CLIENT_TOO_OLD\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ios/1.0.0", "android/1.0.0", "ios/1.4.0", "android/10.0.0"})
    void letsNewerAppsIn(String version) {
        Session owner = shops.registerOwner();

        assertThat(api.get("/shop")
                        .as(owner)
                        .header("X-Client-Version", version)
                        .send()
                        .status())
                .isEqualTo(200);
    }
}
