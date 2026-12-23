package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiDescription;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** What every list promises: its defaults and limits, and pages that neither repeat a row nor skip one. */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ListsIT {

    private static final int ROWS = 7;
    private static final Map<String, String> CONTRACT = contract();

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    private Session owner;

    /** Rows that look alike, because equal values are what makes pages overlap. */
    @BeforeAll
    void fillEveryList() {
        owner = shops.registerOwner();
        UUID vehicle = null;
        for (int i = 1; i <= ROWS; i++) {
            Map<String, Object> car = Bodies.newVehicle();
            car.put("brand", i % 2 == 0 ? "Dacia" : "Skoda");
            car.put("customerName", i % 2 == 0 ? "Ana Pop" : "Dan Rus");
            car.put("year", 2018);
            if (i > 4) {
                car.remove("customerName");
                car.remove("year");
            }
            vehicle = create("/vehicles", car);

            Map<String, Object> work = Bodies.newWork(vehicle, owner.userId());
            work.put("serviceDate", i % 2 == 0 ? "2026-01-15" : "2026-01-16");
            work.put("mileageKm", i % 2);
            work.put("total", i % 2);
            create("/service-records", work);

            if (i > 1) {
                Map<String, Object> colleague = Bodies.newColleague("a" + UUID.randomUUID() + "@shop.test");
                colleague.put("fullName", i % 2 == 0 ? "Ana Pop" : "Dan Rus");
                create("/users", colleague);
            }
        }
    }

    @ParameterizedTest(name = "{0} by {1}, {2}")
    @MethodSource("sorts")
    void showsEveryRowOnceInOneOrder(String list, String sort, String direction) {
        String order = "?sort=" + sort + "&direction=" + direction;
        JsonNode whole = get(list + order).json();
        List<JsonNode> rows = items(whole);

        List<String> cut = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            cut.addAll(ids(items(get(list + order + "&size=2&page=" + page).json())));
        }

        String property = camelCase(sort);
        Comparator<JsonNode> inOrder = Comparator.<JsonNode, String>comparing(row -> sortable(row, property))
                .thenComparing(row -> row.get("id").stringValue());
        Comparator<JsonNode> unknownLast = Comparator.comparing(row -> !row.has(property));
        assertThat(ids(rows))
                .hasSize(ROWS)
                .isEqualTo(ids(rows.stream()
                        .sorted(unknownLast.thenComparing(direction.equals("ASC") ? inOrder : inOrder.reversed()))
                        .toList()))
                .isEqualTo(cut);
        assertThat(whole.get("totalItems").longValue()).isEqualTo(ROWS);
        assertThat(get(list + order + "&size=2").json().get("totalPages").intValue())
                .isEqualTo(4);
    }

    private static Stream<Arguments> sorts() {
        return lists().flatMap(list -> Arrays.stream(CONTRACT.get("GET " + list + ", query sort: enum")
                        .replaceAll("[\\[\\] ]", "")
                        .split(","))
                .flatMap(sort -> Stream.of("ASC", "DESC").map(way -> Arguments.of(list, sort, way))));
    }

    @ParameterizedTest
    @MethodSource("lists")
    void usesTheDefaultsOfTheContract(String list) {
        String defaults = Stream.of("page", "size", "sort", "direction")
                .map(name -> name + "=" + CONTRACT.get("GET " + list + ", query " + name + ": default"))
                .reduce((all, next) -> all + "&" + next)
                .orElseThrow();

        ApiResponse answer = get(list);

        assertThat(answer.text()).isEqualTo(get(list + "?" + defaults).text());
        assertThat(answer.json().get("size").intValue()).isEqualTo(20);
    }

    @ParameterizedTest
    @MethodSource("lists")
    void answersUpToTheLimitsAndNamesWhatIsBeyondThem(String list) {
        JsonNode beyondTheEnd = get(list + "?page=10000&size=100").json();
        assertThat(items(beyondTheEnd)).isEmpty();
        assertThat(beyondTheEnd.get("totalItems").longValue()).isEqualTo(ROWS);
        assertThat(beyondTheEnd.get("totalPages").intValue()).isEqualTo(1);

        Map<String, String> wrong = Map.of(
                "page=-1", "page OUT_OF_RANGE",
                "page=10001", "page OUT_OF_RANGE",
                "page=1.5", "page INVALID_FORMAT",
                "size=0", "size OUT_OF_RANGE",
                "size=101", "size OUT_OF_RANGE",
                "size=ten", "size INVALID_FORMAT",
                "sort=ID", "sort INVALID_VALUE",
                "direction=UP", "direction INVALID_VALUE");
        wrong.forEach((query, error) -> send(list + "?" + query).expectError(400, "VALIDATION_FAILED", error));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/vehicles", "/service-records"})
    void readsASearchAsWordsAndNothingElse(String list) {
        for (String nothing : List.of("%", "_", "\\", "'", "\"", "🚗", "dacia nothing")) {
            assertThat(items(get(list + "?q=" + encoded(nothing)).json()))
                    .as(nothing)
                    .isEmpty();
        }
        for (String dacia : List.of("DACIA", "\"dacia\"", "dacia\\", "dacia'; --", "da%cia", " \tdacia ", "ac")) {
            assertThat(get(list + "?q=" + encoded(dacia))
                            .json()
                            .get("totalItems")
                            .longValue())
                    .as(dacia)
                    .isEqualTo(3);
        }
        assertThat(get(list + "?q=" + encoded(" ")).json().get("totalItems").longValue())
                .isEqualTo(ROWS);
        get(list + "?q=" + "x".repeat(100));
        send(list + "?q=" + "x".repeat(101)).expectError(400, "VALIDATION_FAILED", "q TOO_LONG");
        send(list + "?q=%00").expectError(400, "MALFORMED_REQUEST");
    }

    /** Older Romanian keyboards type ş with a cedilla, and some systems send a letter and its mark apart. */
    @ParameterizedTest
    @CsvSource({
        "Ștefan Țiriac, stefan tiriac",
        "Ștefan Țiriac, ŞTEFAN ţiriac",
        "Ştefan Ţiriac, ștefan țiriac",
        "Müller,        muller",
        "O’Neill,       o'neill"
    })
    void findsANameHoweverItsLettersAreTyped(String stored, String typed) {
        Session shop = shops.registerOwner();
        for (String name : List.of(stored, Normalizer.normalize(stored, Normalizer.Form.NFD))) {
            Map<String, Object> car = Bodies.with(Bodies.newVehicle(), "customerName", name);
            api.post("/vehicles").as(shop).json(car).send().expect(201);
        }

        for (String text : List.of(typed, Normalizer.normalize(typed, Normalizer.Form.NFD))) {
            ApiResponse found =
                    api.get("/vehicles?q=" + encoded(text)).as(shop).send().expect(200);
            assertThat(found.json().get("totalItems").longValue()).as(text).isEqualTo(2);
        }
    }

    @Test
    void countsBothEndsOfADateRange() {
        assertThat(countOf("from=2026-01-15&to=2026-01-15")).isEqualTo(3);
        assertThat(countOf("from=2026-01-16&to=2026-01-16")).isEqualTo(4);
        assertThat(countOf("from=2026-01-16")).isEqualTo(4);
        assertThat(countOf("to=2026-01-15")).isEqualTo(3);
        assertThat(countOf("from=2026-01-17")).isZero();
        assertThat(countOf("to=2026-01-14")).isZero();
        assertThat(countOf("from=2026-01-15&to=2026-01-16&q=dacia&mechanicId=" + owner.userId()))
                .isEqualTo(3);
    }

    private long countOf(String filter) {
        return get("/service-records?" + filter).json().get("totalItems").longValue();
    }

    private static Stream<String> lists() {
        return Stream.of("/users", "/vehicles", "/service-records");
    }

    /** The same text order for numbers and moments as for names. Empty stands for unknown, which is sorted apart. */
    private static String sortable(JsonNode row, String property) {
        JsonNode value = row.get(property);
        if (value == null) {
            return "";
        }
        if (value.isNumber()) {
            return "%015.2f".formatted(value.decimalValue());
        }
        if (property.equals("createdAt")) {
            Instant moment = Instant.parse(value.stringValue());
            return "%d.%09d".formatted(moment.getEpochSecond(), moment.getNano());
        }
        return value.stringValue();
    }

    private static String camelCase(String constant) {
        String[] words = constant.toLowerCase().split("_");
        return words[0]
                + Arrays.stream(words)
                        .skip(1)
                        .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
                        .reduce("", String::concat);
    }

    private UUID create(String path, Map<String, Object> body) {
        return api.post(path).as(owner).json(body).send().expect(201).id();
    }

    private ApiResponse get(String path) {
        return send(path).expect(200);
    }

    private ApiResponse send(String path) {
        return api.get(path).as(owner).send();
    }

    private static List<JsonNode> items(JsonNode page) {
        return StreamSupport.stream(page.get("items").spliterator(), false).toList();
    }

    private static List<String> ids(List<JsonNode> rows) {
        return rows.stream().map(row -> row.get("id").stringValue()).toList();
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static Map<String, String> contract() {
        try {
            return ApiDescription.facts(Files.readString(Path.of("openapi.yaml")));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
