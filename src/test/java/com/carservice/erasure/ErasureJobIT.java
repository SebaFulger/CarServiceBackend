package com.carservice.erasure;

import static com.carservice.support.Bodies.closure;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** What a restore brings back is here simply there, together with the row that restore.sh has carried over. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ErasureJobIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private ErasureJob job;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void erasesACustomerAgainWhomARestoreHasBroughtBack() {
        Session owner = shops.registerOwner();
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        UUID car = shops.addVehicle(owner, customer);
        shops.addWork(owner, car);
        shops.addFile(owner, car);
        UUID other = shops.addCustomer(owner, "Dan Rus");
        rememberErasure(customer, "CUSTOMER", owner.shopId());

        job.eraseDue();
        job.eraseDue();

        api.get("/customers/" + customer).as(owner).send().expectError(404, "CUSTOMER_NOT_FOUND");
        api.get("/vehicles/" + car).as(owner).send().expectError(404, "VEHICLE_NOT_FOUND");
        api.get("/customers/" + other).as(owner).send().expect(200);
        JsonNode log = api.get("/audit-log?action=ERASED")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items");
        assertThat(log).hasSize(1);
        assertThat(log.get(0).get("actor").stringValue()).isEqualTo("SYSTEM");
        assertThat(log.get(0).has("user")).isFalse();
        assertThat(log.get(0).get("subjectId").stringValue()).isEqualTo(customer.toString());
    }

    @Test
    void erasesAShopAgainWhateverStateItHadInTheBackup() {
        Session owner = shops.registerOwner();
        shops.addWork(owner, shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop")));
        rememberErasure(owner.shopId(), "SHOP", owner.shopId());

        job.eraseDue();

        assertThat(rows.of(owner.shopId())).singleElement().asString().startsWith("erasures ");
    }

    /** The ids are random, so this never happens by itself. */
    @Test
    void takesTheShopIntoAccount() {
        Session owner = shops.registerOwner();
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        rememberErasure(customer, "CUSTOMER", shops.registerOwner().shopId());

        job.eraseDue();

        api.get("/customers/" + customer).as(owner).send().expect(200);
    }

    @Test
    void sharesTheWorkBetweenInstancesWithoutDoingItTwice(CapturedOutput output) throws Exception {
        Session owner = shops.registerOwner();
        List<UUID> customers = new ArrayList<>();
        List<UUID> closed = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID customer = shops.addCustomer(owner, "Ana Pop");
            shops.addWork(owner, shops.addVehicle(owner, customer));
            rememberErasure(customer, "CUSTOMER", owner.shopId());
            customers.add(customer);
            Session leaving = shops.registerOwner();
            shops.addWork(leaving, shops.addVehicle(leaving, shops.addCustomer(leaving, "Dan Rus")));
            api.post("/shop/closure")
                    .as(leaving)
                    .json(closure(leaving.password()))
                    .send()
                    .expect(200);
            closed.add(leaving.shopId());
        }
        clock.advance(Duration.ofDays(31));
        var ready = new CountDownLatch(4);

        try (var instances = Executors.newFixedThreadPool(4)) {
            List<Future<?>> runs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                runs.add(instances.submit(() -> {
                    ready.countDown();
                    ready.await();
                    job.eraseDue();
                    return null;
                }));
            }
            for (Future<?> run : runs) {
                run.get();
            }
        }

        assertThat(output).doesNotContain("Could not erase");
        closed.forEach(shop -> {
            assertThat(rows.of(shop)).hasSize(1);
            assertThat(output).containsOnlyOnce("Erased shop " + shop);
        });
        customers.forEach(customer -> assertThat(output).containsOnlyOnce("Erased customer " + customer));
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE shop_id = ? AND action = 'ERASED'")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isEqualTo(customers.size());
    }

    private void rememberErasure(UUID subject, String kind, UUID shop) {
        jdbc.sql("INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (?, ?, ?, now())")
                .params(subject, kind, shop)
                .update();
    }
}
