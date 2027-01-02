package com.carservice.appointment;

import static com.carservice.support.Bodies.settingsChange;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestShops;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class ShopSettingsIT {

    private static final LocalDate AFTER_TWO_WEEKS =
            LocalDate.now(ZoneId.of("Europe/Bucharest")).plusDays(14);

    private static final String UNTIL_SOMEBODY_CHANGES_THEM = """
            {"openingHours":[{"weekday":"MONDAY","opens":"08:00","closes":"17:00"},\
            {"weekday":"TUESDAY","opens":"08:00","closes":"17:00"},\
            {"weekday":"WEDNESDAY","opens":"08:00","closes":"17:00"},\
            {"weekday":"THURSDAY","opens":"08:00","closes":"17:00"},\
            {"weekday":"FRIDAY","opens":"08:00","closes":"17:00"}],\
            "notices":[],"sms":{"available":true,"used":0,"limit":10,"countedUntil":"%s"},"version":-1}""".formatted(AFTER_TWO_WEEKS);

    private static final String SAVED = """
            {"openingHours":[{"weekday":"MONDAY","opens":"08:30","closes":"18:00"},\
            {"weekday":"SATURDAY","opens":"09:00","closes":"13:00"}],\
            "notices":[],"sms":{"available":true,"used":0,"limit":10,"countedUntil":"%s"},"version":0}""".formatted(AFTER_TWO_WEEKS);

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    private Session owner;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
    }

    @Test
    void showsTheUsualHoursUntilSomebodyChangesThem() {
        assertThat(get()).isEqualTo(UNTIL_SOMEBODY_CHANGES_THEM);

        assertThat(save(settingsChange(-1)).expect(200).text()).isEqualTo(SAVED);

        assertThat(get()).isEqualTo(SAVED);
    }

    @Test
    void replacesAllDaysEachTime() {
        save(settingsChange(-1)).expect(200);

        ApiResponse closed =
                save(with(settingsChange(0), "openingHours", List.of())).expect(200);

        assertThat(closed.json().get("version").intValue()).isEqualTo(1);
        assertThat(closed.json().get("openingHours")).isEmpty();
        assertThat(get()).isEqualTo(closed.text());
        save(with(settingsChange(1), "openingHours", List.of(day("SUNDAY", "00:00", "23:59"))))
                .expect(200);
        assertThat(get()).contains("[{\"weekday\":\"SUNDAY\",\"opens\":\"00:00\",\"closes\":\"23:59\"}]");
    }

    @Test
    void refusesAnOlderVersion() {
        save(settingsChange(0)).expectError(409, "STALE_VERSION");
        save(settingsChange(-1)).expect(200);

        save(settingsChange(-1)).expectError(409, "STALE_VERSION");
        save(with(settingsChange(1), "openingHours", List.of())).expectError(409, "STALE_VERSION");

        assertThat(get()).isEqualTo(SAVED);
        assertThat(save(settingsChange(0)).expect(200).json().get("version").intValue())
                .as("nothing has changed")
                .isZero();
    }

    /** There is nothing yet that they could take turns at. */
    @RepeatedTest(5)
    void savesOnlyTheFirstOfTwoOwnersWhoBeginAtTheSameMoment() {
        List<ApiResponse> answers = Race.of(6, () -> save(settingsChange(-1)));

        assertThat(answers).filteredOn(answer -> answer.status() == 200).hasSize(1);
        assertThat(answers)
                .filteredOn(answer -> answer.status() != 200)
                .allSatisfy(answer -> answer.expectError(409, "STALE_VERSION"));
        assertThat(get()).isEqualTo(SAVED);
    }

    @Test
    void namesTheDayThatIsWrong() {
        List<String> before = rows.of(owner.shopId());
        save(hours(day("MONDAY", "08:00", "12:00"), day("MONDAY", "13:00", "17:00")))
                .expectError(400, "VALIDATION_FAILED", "openingHours[1].weekday INVALID_VALUE");
        save(hours(day("MONDAY", "08:00", "12:00"), day("TUESDAY", "17:00", "08:00")))
                .expectError(400, "VALIDATION_FAILED", "openingHours[1].closes OUT_OF_RANGE");
        save(hours(day("MONDAY", "08:00", "08:00")))
                .expectError(400, "VALIDATION_FAILED", "openingHours[0].closes OUT_OF_RANGE");
        save(with(settingsChange(-1), "openingHours", Collections.nCopies(8, day("MONDAY", "08:00", "17:00"))))
                .expectError(400, "VALIDATION_FAILED", "openingHours TOO_LONG");
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    /** Whoever gets a message has to be able to call the shop. */
    @Test
    void switchesMessagesOnOnlyWithAPhoneOfTheShop() {
        var some = with(settingsChange(-1), "notices", List.of("ROAD_TAX", "APPOINTMENT", "ROAD_TAX"));
        save(some).expectError(400, "VALIDATION_FAILED", "notices INVALID_VALUE");
        assertThat(get()).isEqualTo(UNTIL_SOMEBODY_CHANGES_THEM);
        api.put("/shop").as(owner).json(shopChange(0)).send().expect(200);

        assertThat(save(some).expect(200).text()).contains("\"notices\":[\"APPOINTMENT\",\"ROAD_TAX\"]");

        assertThat(get()).contains("\"notices\":[\"APPOINTMENT\",\"ROAD_TAX\"]");
        for (String each : List.of("APPOINTMENT", "INSPECTION", "INSURANCE", "ROAD_TAX", "MAINTENANCE")) {
            int version = api.get("/shop/settings")
                    .as(owner)
                    .send()
                    .json()
                    .get("version")
                    .intValue();
            save(with(settingsChange(version), "notices", List.of(each))).expect(200);
            assertThat(get()).contains("\"notices\":[\"" + each + "\"]");
        }
        assertThat(api.get("/audit-log?action=UPDATED&size=1&page=5&subjectId=" + owner.shopId())
                        .as(owner)
                        .send()
                        .expect(200)
                        .text())
                .contains("{\"field\":\"notices\",\"after\":\"APPOINTMENT, ROAD_TAX\"}");
    }

    @Test
    void logsThatTheHoursHaveChanged() {
        save(settingsChange(-1)).expect(200);
        save(settingsChange(0)).expect(200);

        assertThat(api.get("/audit-log?action=UPDATED&subjectId=" + owner.shopId())
                        .as(owner)
                        .send()
                        .expect(200)
                        .text())
                .contains("\"changes\":[{\"field\":\"openingHours\"}]", "\"totalItems\":1");
    }

    private ApiResponse save(Map<String, Object> settings) {
        return api.put("/shop/settings").as(owner).json(settings).send();
    }

    private String get() {
        return api.get("/shop/settings").as(owner).send().expect(200).text();
    }

    @SafeVarargs
    private static Map<String, Object> hours(Map<String, String>... days) {
        return with(settingsChange(-1), "openingHours", List.of(days));
    }

    private static Map<String, String> day(String weekday, String opens, String closes) {
        return Map.of("weekday", weekday, "opens", opens, "closes", closes);
    }
}
