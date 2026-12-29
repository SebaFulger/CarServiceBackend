package com.carservice.document;

import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.PdfFile;
import com.carservice.support.Session;
import com.carservice.support.SharedStorage;
import com.carservice.support.ShopRows;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class ReportIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private EntityManagerFactory database;

    private Session owner;
    private UUID car;

    @BeforeEach
    void openAShopWithACar() {
        owner = shops.registerOwner();
        car = shops.addVehicle(owner, shops.addCustomer(owner, "Ștefănescu Ana 🚗"));
    }

    @Test
    void showsOnlyFinishedWorkInTheHistoryAndNoNotes() {
        addWork("DONE", "Schimb de ulei", "2026-01-10");
        addWork("INVOICED", "Plăcuțe față", "2026-01-12");
        addWork("DRAFT", "De verificat", "2026-01-13");
        addWork("IN_PROGRESS", "Ambreiaj", "2026-01-14");
        List<String> before = rows.of(owner.shopId());

        ApiResponse answer = report("/vehicles/" + car, "").expect(200);

        assertThat(answer.header("Content-Type")).isEqualTo("application/pdf");
        assertThat(answer.header("Content-Disposition")).isEqualTo("attachment; filename=\"report.pdf\"");
        String text = PdfFile.of(answer.content()).text();
        assertThat(text)
                .contains(
                        "Atelier Nord",
                        "Istoric service",
                        "Dacia Logan",
                        "Client Ștefănescu Ana ?",
                        "Total 1.980,50 lei")
                .doesNotContain("De verificat", "Ambreiaj", "Cheia de rezervă", "Sună după ora 16");
        assertThat(text.indexOf("Plăcuțe față")).isPositive().isLessThan(text.indexOf("Schimb de ulei"));
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @Test
    void showsAJobInAnyStatusAndSaysIfItIsNotFinished() {
        UUID draft = addWork("DRAFT", "Ambreiaj", "2026-01-13");
        UUID done = addWork("DONE", "Frâne", "2026-01-13");

        assertThat(textOf("/service-records/" + draft, "?language=EN"))
                .contains("Job report", "Work in progress", "Ambreiaj", "Manoperă distribuție Labour 4.5 180.00 810.00")
                .doesNotContain("Frâne");
        assertThat(textOf("/service-records/" + done, ""))
                .contains("Raport de lucrare")
                .doesNotContain("neterminată");
    }

    @Test
    void namesTheOwnerOfTodayInTheHistoryAndTheOneFromThenOnTheJob() {
        UUID work = addWork("DONE", "Frâne", "2026-01-13");
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(Bodies.ownerChange(shops.addCustomer(owner, "Dan Rus"), "TRANSFER", 0))
                .send()
                .expect(200);

        assertThat(textOf("/vehicles/" + car, "")).contains("Client Dan Rus");
        assertThat(textOf("/service-records/" + work, "")).contains("Client Ștefănescu Ana");
    }

    @Test
    void showsTheLogoAndGoesWithoutItWhileTheStorageIsSilent() {
        api.put("/uploads/logo")
                .as(owner)
                .file("image/png", TestFiles.png())
                .send()
                .expect(200);
        assertThat(PdfFile.of(report("/vehicles/" + car, "").expect(200).content())
                        .pictures())
                .isOne();

        SharedStorage.whileSilent(() -> assertThat(
                        PdfFile.of(report("/vehicles/" + car, "").expect(200).content())
                                .pictures())
                .isZero());
    }

    /** Whatever type the client asks for, because nobody can open an error that is called a PDF. */
    @Test
    void refusesInJson() {
        api.get("/vehicles/" + UUID.randomUUID() + "/report.pdf")
                .as(owner)
                .header("Accept", "application/pdf")
                .send()
                .expectError(404, "VEHICLE_NOT_FOUND");
        report("/vehicles/" + car, "?language=ro").expectError(400, "VALIDATION_FAILED", "language INVALID_VALUE");
        api.get("/vehicles/" + car + "/report.pdf")
                .as(owner)
                .header("Accept", "application/json")
                .send()
                .expectError(406, "NOT_ACCEPTABLE");
    }

    @Test
    void readsManyJobsWithAsManyStatementsAsOne() {
        addWork("DONE", "Frâne", "2026-01-13");
        long forOne = statementsOfAHistory();
        for (int i = 0; i < 5; i++) {
            addWork("DONE", "Frâne", "2026-01-13");
        }

        assertThat(statementsOfAHistory()).isEqualTo(forOne);
    }

    private long statementsOfAHistory() {
        Statistics statistics = database.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            report("/vehicles/" + car, "").expect(200);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private UUID addWork(String status, String description, String day) {
        var body = with(with(Bodies.newWork(car, owner.userId()), "status", status), "description", description);
        return api.post("/service-records")
                .as(owner)
                .json(with(body, "serviceDate", day))
                .send()
                .expect(201)
                .id();
    }

    private String textOf(String subject, String query) {
        return PdfFile.of(report(subject, query).expect(200).content()).text();
    }

    private ApiResponse report(String subject, String query) {
        return api.get(subject + "/report.pdf" + query).as(owner).send();
    }
}
