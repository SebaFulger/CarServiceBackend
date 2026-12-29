package com.carservice.servicerecord;

import static com.carservice.support.Bodies.line;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * For one release a trigger makes a line of a total that has none, and would repair a mistake of ours without a word. So
 * it is switched off here. The class goes with the trigger.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WorkTotalsIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private JdbcClient jdbc;

    @BeforeAll
    void switchTheTriggerOff() {
        jdbc.sql("ALTER TABLE service_records DISABLE TRIGGER tr_service_records_legacy_total")
                .update();
    }

    @AfterAll
    void switchTheTriggerOn() {
        jdbc.sql("ALTER TABLE service_records ENABLE TRIGGER tr_service_records_legacy_total")
                .update();
    }

    @Test
    void keepsEveryTotalTheSumOfItsLinesByItself() {
        Session owner = shops.registerOwner();
        UUID vehicle = shops.addVehicle(owner);

        UUID work = shops.addWork(owner, vehicle);
        assertThat(totalAndLinesOf(work)).isEqualTo("1980.50 = 810.00 + 1170.50");

        change(owner, work, "lines", workChange(owner.userId(), 0).get("lines"), 0);
        assertThat(totalAndLinesOf(work)).isEqualTo("2230.00 = 810.00 + 1170.50 + 249.50");

        change(
                owner,
                work,
                "lines",
                List.of(line("PART", "Șaibă", "0.5", "0.01"), line("LABOR", "x", "1.5", "10.01")),
                1);
        assertThat(totalAndLinesOf(work)).isEqualTo("15.03 = 0.01 + 15.02");

        change(owner, work, "lines", null, 2);
        assertThat(totalAndLinesOf(work)).isEqualTo("0.00 = 0");

        UUID forFree = api.post("/service-records")
                .as(owner)
                .json(with(newWork(vehicle, owner.userId()), "lines", List.of(line("LABOR", "Garanție", "1", "0"))))
                .send()
                .expect(201)
                .id();
        assertThat(totalAndLinesOf(forFree)).isEqualTo("0.00 = 0.00");
    }

    /** Whatever else changes, and whoever refuses: the sum stays. */
    @Test
    void leavesTotalsAloneWithEveryOtherWrite() {
        Session owner = shops.registerOwner();
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID vehicle = shops.addVehicle(owner, ana);
        UUID work = shops.addWork(owner, vehicle);

        api.put("/service-records/" + work)
                .as(owner)
                .json(with(with(newWork(vehicle, owner.userId()), "status", "INVOICED"), "version", 0))
                .send()
                .expect(200);
        api.put("/vehicles/" + vehicle + "/customer")
                .as(owner)
                .json(Bodies.ownerChange(shops.addCustomer(owner, "Dan Rus"), "CORRECTION", 0))
                .send()
                .expect(200);
        api.put("/service-records/" + work)
                .as(owner)
                .json(workChange(owner.userId(), 0))
                .send()
                .expectError(409, "STALE_VERSION");
        assertThat(totalAndLinesOf(work)).isEqualTo("1980.50 = 810.00 + 1170.50");

        api.delete("/service-records/" + work).as(owner).send().expect(204);
        assertThat(totalAndLinesOf(work)).isEqualTo("1980.50 = 810.00 + 1170.50");
    }

    private void change(Session owner, UUID work, String field, Object value, int version) {
        api.put("/service-records/" + work)
                .as(owner)
                .json(with(workChange(owner.userId(), version), field, value))
                .send()
                .expect(200);
    }

    private String totalAndLinesOf(UUID work) {
        return jdbc.sql("""
                        SELECT total || ' = ' || coalesce((SELECT string_agg(line_total::text, ' + ' ORDER BY position)
                                                           FROM work_lines WHERE service_record_id = work.id), '0')
                        FROM service_records work WHERE id = ?""").param(work).query(String.class).single();
    }
}
