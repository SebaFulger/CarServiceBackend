package com.carservice.document;

import static com.carservice.support.Bodies.ownerChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@IntegrationTest
class CustomerExportIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private EntityManagerFactory database;

    private Session owner;
    private UUID ana;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        ana = shops.addCustomer(owner, "Ana Pop");
    }

    @Test
    void hasEverythingAboutTheCustomerAsTheRestOfTheApiShowsIt() {
        UUID car = shops.addVehicle(owner, ana);
        UUID work = shops.addWork(owner, car);
        addFile("bon.jpg", car, work);
        addFile("fata.jpg", car, null);
        UUID sold = shops.addVehicle(owner, ana);
        UUID pastWork = shops.addWork(owner, sold);
        addFile("inainte.jpg", sold, pastWork);
        give(sold, shops.addCustomer(owner, "Dan Rus"));
        // Neither theirs now, nor brought in by them.
        shops.addWork(owner, sold);
        UUID othersCar = shops.addVehicle(owner, shops.addCustomer(owner, "Ion Lup"));
        shops.addWork(owner, othersCar);
        shops.addFile(owner, othersCar);

        JsonNode export = export(ana);

        assertThat(export.get("shopName").stringValue()).isEqualTo("Atelier Nord");
        assertThat(export.get("customer")).isEqualTo(get("/customers/" + ana));
        assertThat(export.get("vehicles")).singleElement().isEqualTo(get("/vehicles/" + car));
        assertThat(export.get("serviceRecords"))
                .containsExactly(get("/service-records/" + pastWork), get("/service-records/" + work));
        assertThat(namesIn(export)).containsExactly("bon.jpg", "fata.jpg", "inainte.jpg");
        JsonNode file = export.get("attachments").get(0);
        assertThat(file.get("vehicleId").stringValue()).isEqualTo(car.toString());
        assertThat(file.get("serviceRecordId").stringValue()).isEqualTo(work.toString());
        assertThat(file.get("contentType").stringValue()).isEqualTo("image/jpeg");
        assertThat(file.get("sizeBytes").intValue()).isEqualTo(TestFiles.jpeg().length);
        assertThat(export.toString()).doesNotContain("Dan Rus", "Ion Lup");
    }

    /** It is made to be handed over, and the person before is somebody else. */
    @Test
    void doesNotNameWhoHadTheVehicleBefore() {
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        UUID car = shops.addVehicle(owner, dan);
        UUID work = shops.addWork(owner, car);
        give(car, ana);

        JsonNode export = export(ana);

        assertThat(export.toString()).doesNotContain("Dan Rus", dan.toString());
        ObjectNode shown = (ObjectNode) get("/service-records/" + work);
        shown.remove("customer");
        assertThat(export.get("serviceRecords")).singleElement().isEqualTo(shown);
    }

    @Test
    void worksForAnArchivedCustomerWithoutAnythingAndIsLogged() {
        api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);

        JsonNode export = export(ana);

        assertThat(export.get("vehicles")).isEmpty();
        assertThat(export.get("serviceRecords")).isEmpty();
        assertThat(export.get("attachments")).isEmpty();
        ApiResponse log = api.get("/audit-log?subjectId=" + ana + "&action=EXPORTED")
                .as(owner)
                .send()
                .expect(200);
        assertThat(log.items("subject")).containsExactly("CUSTOMER");
        assertThat(log.text()).doesNotContain("Ana Pop");
    }

    @Test
    void readsManyVehiclesWithAsManyStatementsAsOne() {
        shops.addWork(owner, shops.addVehicle(owner, ana));
        long forOne = statementsOfAnExport();
        for (int i = 0; i < 4; i++) {
            shops.addWork(owner, shops.addVehicle(owner, ana));
        }

        assertThat(statementsOfAnExport()).isEqualTo(forOne);
    }

    private long statementsOfAnExport() {
        Statistics statistics = database.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            export(ana);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private JsonNode export(UUID customer) {
        return get("/customers/" + customer + "/export");
    }

    private JsonNode get(String path) {
        return api.get(path).as(owner).send().expect(200).json();
    }

    private static List<String> namesIn(JsonNode export) {
        return StreamSupport.stream(export.get("attachments").spliterator(), false)
                .map(file -> file.get("fileName").stringValue())
                .toList();
    }

    private void addFile(String name, UUID car, UUID work) {
        api.post("/uploads/attachments?fileName=" + name + "&vehicleId=" + car
                        + (work == null ? "" : "&serviceRecordId=" + work))
                .as(owner)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expect(201);
    }

    private void give(UUID car, UUID customer) {
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(customer, "TRANSFER", 0))
                .send()
                .expect(200);
    }
}
