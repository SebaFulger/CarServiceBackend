package com.carservice.jobtemplate;

import static com.carservice.support.Bodies.newTemplate;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class JobTemplateIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Test
    void keepsACommonJobWithItsLinesInTheirOrder() {
        Session owner = shops.registerOwner();

        ApiResponse created = create(owner, with(newTemplate(), "name", "Schimb ulei"));

        JsonNode template = created.expect(201).json();
        assertThat(template.propertyNames())
                .containsExactlyInAnyOrder(
                        "id", "name", "description", "warrantyNote", "lines", "maintenance", "updatedAt", "version");
        assertThat(created.text()).contains("""
                        "lines":[{"kind":"LABOR","description":"Manoperă schimb ulei","quantity":0.500},\
                        {"kind":"PART","description":"Ulei 5W-30","quantity":4.300,"unitPrice":48.90}],\
                        "maintenance":{"intervalKm":10000,"intervalMonths":12}""");
        assertThat(get(owner, created.id()).expect(200).json()).isEqualTo(template);
        assertThat(api.get("/job-templates")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("items")
                        .get(0))
                .isEqualTo(template);
    }

    @Test
    void replacesTheLinesAndCountsThatAsAChange() {
        Session owner = shops.registerOwner();
        UUID id = shops.addTemplate(owner);
        Map<String, Object> filter =
                Map.of("kind", "PART", "description", "Filtru de ulei", "quantity", 1, "unitPrice", 35);
        String name = get(owner, id).json().get("name").stringValue();
        Map<String, Object> change = with(with(newTemplate(), "name", name), "lines", List.of(filter));

        ApiResponse changed = update(owner, id, with(change, "version", 0)).expect(200);

        assertThat(changed.json().get("version").intValue()).isEqualTo(1);
        assertThat(changed.text())
                .contains(
                        "\"lines\":[{\"kind\":\"PART\",\"description\":\"Filtru de ulei\",\"quantity\":1.000,\"unitPrice\":35.00}]");
        assertThat(get(owner, id).json()).isEqualTo(changed.json());
        update(owner, id, with(change, "version", 0)).expectError(409, "STALE_VERSION");

        // Saved again as it is.
        assertThat(update(owner, id, with(change, "version", 1))
                        .expect(200)
                        .json()
                        .get("version")
                        .intValue())
                .isEqualTo(1);
        assertThat(update(owner, id, Map.of("name", "Diagnoză", "version", 1))
                        .expect(200)
                        .json()
                        .propertyNames())
                .containsExactlyInAnyOrder("id", "name", "lines", "maintenance", "updatedAt", "version");
    }

    @Test
    void takesANameOnlyOnceWhateverItsCaseAndDiacritics() {
        Session owner = shops.registerOwner();
        UUID brakes = create(owner, Map.of("name", "Plăcuțe față")).expect(201).id();
        UUID other = create(owner, Map.of("name", "Diagnoză")).expect(201).id();

        create(owner, Map.of("name", "PLACUTE FATA")).expectError(409, "TEMPLATE_NAME_TAKEN", "name TAKEN");
        update(owner, other, Map.of("name", "placuțe fața", "version", 0))
                .expectError(409, "TEMPLATE_NAME_TAKEN", "name TAKEN");
        update(owner, brakes, Map.of("name", "PLĂCUȚE FAȚĂ", "version", 0)).expect(200);

        api.delete("/job-templates/" + brakes).as(owner).send().expect(204);
        get(owner, brakes).expectError(404, "JOB_TEMPLATE_NOT_FOUND");
        update(owner, brakes, Map.of("name", "x", "version", 1)).expectError(404, "JOB_TEMPLATE_NOT_FOUND");
        api.delete("/job-templates/" + brakes).as(owner).send().expectError(404, "JOB_TEMPLATE_NOT_FOUND");
        create(owner, Map.of("name", "Placute fata")).expect(201);
    }

    @Test
    void listsByNameTheRomanianWay() {
        Session owner = shops.registerOwner();
        for (String name : List.of("Țevi de frână", "Tobă", "Ștergătoare", "Suspensie", "Ulei", "ambreiaj")) {
            create(owner, Map.of("name", name)).expect(201);
        }

        assertThat(api.get("/job-templates").as(owner).send().expect(200).items("name"))
                .containsExactly("ambreiaj", "Suspensie", "Ștergătoare", "Tobă", "Țevi de frână", "Ulei");
        assertThat(api.get("/job-templates?size=2&page=1")
                        .as(owner)
                        .send()
                        .expect(200)
                        .items("name"))
                .containsExactly("Ștergătoare", "Tobă");
        api.get("/job-templates?size=101").as(owner).send().expectError(400, "VALIDATION_FAILED", "size OUT_OF_RANGE");
    }

    @Test
    void namesTheLineThatIsWrong() {
        Session owner = shops.registerOwner();
        Map<String, Object> good = Map.of("kind", "LABOR", "description", "Manoperă", "quantity", 1);

        createWithLines(owner, List.of(good, with(good, "quantity", 0)))
                .expectError(400, "VALIDATION_FAILED", "lines[1].quantity OUT_OF_RANGE");
        createWithLines(owner, List.of(with(good, "description", " "), with(good, "unitPrice", -1)))
                .expectError(
                        400, "VALIDATION_FAILED", "lines[0].description REQUIRED", "lines[1].unitPrice OUT_OF_RANGE");
        createWithLines(owner, Collections.singletonList(null))
                .expectError(400, "VALIDATION_FAILED", "lines[0] REQUIRED");
        createWithLines(owner, List.of(good, "text")).expectError(400, "VALIDATION_FAILED", "lines[1] INVALID_FORMAT");
        createWithLines(owner, Collections.nCopies(50, good)).expect(201);
        createWithLines(owner, Collections.nCopies(51, good)).expectError(400, "VALIDATION_FAILED", "lines TOO_LONG");
    }

    /** We do not convert, so a price in lei must not become one in euro. */
    @Test
    void keepsTheCurrencyOfItsPrices() {
        Session owner = shops.registerOwner();
        UUID withPrices = shops.addTemplate(owner);
        Map<String, Object> euro = with(shopChange(0), "currency", "EUR");

        api.put("/shop").as(owner).json(euro).send().expectError(409, "CURRENCY_LOCKED");

        create(owner, Map.of("name", "Fără prețuri")).expect(201);
        api.delete("/job-templates/" + withPrices).as(owner).send().expect(204);
        api.put("/shop").as(owner).json(euro).send().expect(200);
    }

    private ApiResponse createWithLines(Session owner, List<?> lines) {
        return create(owner, with(newTemplate(), "lines", lines));
    }

    private ApiResponse create(Session owner, Map<String, Object> template) {
        return api.post("/job-templates").as(owner).json(template).send();
    }

    private ApiResponse get(Session caller, UUID id) {
        return api.get("/job-templates/" + id).as(caller).send();
    }

    private ApiResponse update(Session owner, UUID id, Map<String, Object> change) {
        return api.put("/job-templates/" + id).as(owner).json(change).send();
    }
}
