package com.carservice.document;

import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newWork;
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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class ExportIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
    }

    @Test
    void writesCustomersAsARomanianSpreadsheetReadsThem() {
        UUID ana = addCustomer("Ștefănescu; \"Ana\"", "+40 744 123 456", "=1+1\nȚine minte");
        addCustomer("Bob", "0744 000 000", "@x");
        api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);

        ApiResponse answer = export("customers.csv").expect(200);

        assertThat(answer.header("Content-Type")).isEqualTo("text/csv;charset=UTF-8");
        assertThat(answer.header("Content-Disposition")).isEqualTo("attachment; filename=\"customers.csv\"");
        assertThat(answer.header("X-Accel-Buffering")).isEqualTo("no");
        assertThat(answer.content()).startsWith(0xEF, 0xBB, 0xBF);
        String[] lines = answer.text().split("\r\n");
        assertThat(lines).hasSize(3);
        assertThat(lines[0])
                .isEqualTo(
                        "\uFEFF\"Nume\";\"Telefon\";\"Email\";\"Adresă\";\"Contact preferat\";"
                                + "\"Acord SMS din\";\"Acord email din\";\"Acord oferte din\";\"Note\";\"Adăugat la\";\"Arhivat la\"");
        assertThat(lines[1])
                .startsWith("\"Bob\";\"0744 000 000\";")
                .contains("\"SMS\"", "\"'@x\"")
                .endsWith(";");
        assertThat(lines[2])
                .startsWith("\"Ștefănescu; \"\"Ana\"\"\";\"'+40 744 123 456\";\"ana.pop@client.test\";")
                .contains("\"'=1+1\nȚine minte\"")
                .doesNotEndWith(";");
    }

    @Test
    void writesVehiclesWithTheirCustomer() {
        shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
        shops.addVehicle(owner);

        String[] lines = export("vehicles.csv?language=EN").expect(200).text().split("\r\n");

        assertThat(lines).hasSize(3);
        assertThat(lines[0]).startsWith("\uFEFF\"License plate\";\"VIN\";\"Brand\";\"Model\";\"Year\"");
        assertThat(String.join("\n", lines))
                .contains(";\"Dacia\";\"Logan\";2018;\"1.5 dCi 90 CP\";\"Diesel\";\"gri\";125000;2027-05-14;2027-01-31;"
                        + "2027-03-01;\"Ana Pop\";\"0700 000 102\";\"Cheia de rezervă e la noi\";")
                .contains(";2027-03-01;;;\"Cheia");
    }

    @Test
    void writesTheWorkOfSomeDaysTheNewestFirst() {
        UUID car = shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
        for (String day : List.of("2026-01-09", "2026-01-10", "2026-01-11", "2026-01-12")) {
            addWork(car, day);
        }

        String romanian = export("service-records.csv?from=2026-01-10&to=2026-01-11")
                .expect(200)
                .text();
        String[] lines = romanian.split("\r\n");

        assertThat(lines).hasSize(3);
        assertThat(lines[1])
                .startsWith("2026-01-11;\"CJ")
                .endsWith(
                        ";\"Dacia\";\"Logan\";\"Ana Pop\";\"Ștefan Moldovan\";125000;\"Înlocuit distribuția\";\"Gata\";"
                                + "\"12 luni la piese\";1980,50;\"RON\"");
        assertThat(lines[2]).startsWith("2026-01-10;");
        assertThat(export("service-records.csv?language=EN").expect(200).text()).contains(";1980.50;\"RON\"\r\n");
        export("service-records.csv?from=2026-01-11&to=2026-01-10")
                .expectError(400, "VALIDATION_FAILED", "to OUT_OF_RANGE");
    }

    @Test
    void speaksTheLanguageOfTheShop() {
        api.put("/shop").as(owner).json(shopChange(0)).send().expect(200);

        assertThat(export("customers.csv").expect(200).text()).startsWith("\uFEFF\"Name\";");
    }

    @Test
    void logsWhoTookWhat() {
        export("customers.csv").expect(200);
        export("vehicles.csv").expect(200);
        export("service-records.csv").expect(200);

        assertThat(api.get("/audit-log?action=EXPORTED")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("items")
                        .valueStream()
                        .map(entry -> entry.get("subject").stringValue() + entry.get("changes")))
                .containsExactly(
                        "SHOP[{\"field\":\"kind\",\"after\":\"SERVICE_RECORDS\"}]",
                        "SHOP[{\"field\":\"kind\",\"after\":\"VEHICLES\"}]",
                        "SHOP[{\"field\":\"kind\",\"after\":\"CUSTOMERS\"}]");
    }

    /** More than one part, so that the shop is asked for again after the first has left. */
    @Test
    void givesTwoShopsThatExportAtOnceOnlyTheirOwnRows() {
        Session other = shops.registerOwner();
        addCustomers(owner, "Ana", 1200);
        addCustomers(other, "Dan", 1200);

        List<ApiResponse> answers = Race.between(
                () -> export("customers.csv"),
                () -> api.get("/exports/customers.csv").as(other).send(),
                () -> export("customers.csv"),
                () -> api.get("/exports/customers.csv").as(other).send());

        for (int i = 0; i < answers.size(); i++) {
            assertThat(answers.get(i).expect(200).text().lines().skip(1))
                    .hasSize(1200)
                    .allMatch(i % 2 == 0 ? line -> line.contains("Ana") : line -> line.contains("Dan"));
        }
    }

    @Test
    void refusesMoreThanFiftyThousandRowsAndLogsNothing() {
        addCustomers(owner, "Ana", 50_000);
        assertThat(export("customers.csv").expect(200).text().lines()).hasSize(50_001);
        addCustomers(owner, "Dan", 1);
        List<String> before = rows.of(owner.shopId());

        export("customers.csv").expectError(400, "EXPORT_TOO_LARGE");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    private ApiResponse export(String file) {
        return api.get("/exports/" + file).as(owner).send();
    }

    private UUID addCustomer(String name, String phone, String notes) {
        return api.post("/customers")
                .as(owner)
                .json(with(with(with(newCustomer(), "name", name), "phone", phone), "notes", notes))
                .send()
                .expect(201)
                .id();
    }

    private void addWork(UUID car, String day) {
        api.post("/service-records")
                .as(owner)
                .json(with(newWork(car, owner.userId()), "serviceDate", day))
                .send()
                .expect(201);
    }

    private void addCustomers(Session shop, String name, int count) {
        jdbc.sql("""
                        INSERT INTO customers (id, shop_id, name, version, created_at, updated_at)
                        SELECT gen_random_uuid(), ?, ? || ' ' || n, 0, now(), now() FROM generate_series(1, ?) AS n""").params(shop.shopId(), name, count).update();
    }
}
