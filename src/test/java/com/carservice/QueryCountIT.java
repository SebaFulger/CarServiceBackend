package com.carservice;

import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What a request costs the database, however large the shop is. */
@IntegrationTest
class QueryCountIT {

    private static final int ROWS = 6;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private EntityManagerFactory database;

    @Autowired
    private JdbcClient jdbc;

    /**
     * After five times PostgreSQL would take a plan for the average shop. For one with 100,000 jobs the
     * maintenance of a vehicle then took 130 ms instead of 3.
     */
    @Test
    void plansEachStatementForTheShopThatAsks() {
        assertThat(jdbc.sql("SHOW plan_cache_mode").query(String.class).single())
                .isEqualTo("force_custom_plan");
    }

    /** Or a long page would take as long as many short ones. */
    @Test
    void readsALongPageWithAsManyStatementsAsAShortOne() {
        Session owner = shops.registerOwner();
        List<Session> team = List.of(owner, shops.addColleague(owner, "MECHANIC"), shops.addColleague(owner, "OWNER"));
        UUID car = shops.addVehicle(owner);
        for (int i = 0; i < ROWS; i++) {
            shops.addFile(team.get(i % team.size()), car);
            shops.addWork(team.get(i % team.size()), shops.addVehicle(owner, shops.addCustomer(owner, "Dan Rus")));
            if (i >= team.size()) {
                shops.addColleague(owner, "MECHANIC");
            }
            shops.invite(owner, Bodies.newEmail(), "MECHANIC");
            shops.addTemplate(owner);
            shops.share(owner, car);
            UUID customer = shops.addCustomer(owner, "Ana Pop");
            messenger.sendALink(owner.shopId(), customer, shops.addVehicle(owner, customer));
        }

        for (String list : List.of(
                "/users",
                "/invitations",
                "/customers",
                "/vehicles",
                "/service-records",
                "/service-records?q=dacia",
                "/job-templates",
                "/audit-log",
                "/messages",
                "/attachments?vehicleId=" + car,
                "/share-links?vehicleId=" + car)) {
            String size = list + (list.contains("?") ? "&" : "?") + "size=";
            assertThat(statementsOf(owner, size + ROWS, ROWS)).as(list).isEqualTo(statementsOf(owner, size + 1, 1));
        }
    }

    /**
     * A car can need many things. For each the page says what comes next, by SMS as well, and one car with thousands of kinds of
     * work would keep the API from all shops.
     */
    @Test
    void readsTheOutlookOfAVehicleWithAsManyStatementsForManyKindsOfWorkAsForOne() {
        Session owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "MAINTENANCE");
        UUID customer = api.post("/customers")
                .as(owner)
                .json(with(with(Bodies.newCustomer(), "phone", Bodies.newPhone()), "emailConsent", false))
                .send()
                .expect(201)
                .id();
        UUID one = shops.addVehicle(owner, customer);
        UUID many = shops.addVehicle(owner, customer);
        addWork(owner, one, 1);
        addWork(owner, many, 250);

        assertThat(statementsOf(owner, "/vehicles/" + many + "/outlook", "kind", 200))
                .isEqualTo(statementsOf(owner, "/vehicles/" + one + "/outlook", "kind", 1));
    }

    /** That is due in the next days, and some of it today. */
    private void addWork(Session owner, UUID car, int kinds) {
        jdbc.sql("""
                        WITH types AS (
                          INSERT INTO job_templates (id, shop_id, name, interval_months, version, created_at, updated_at)
                          SELECT gen_random_uuid(), :shop, i || ' pentru ' || :car, 12, 0, now(), now() FROM generate_series(1, :kinds) AS i
                          RETURNING id, name)
                        INSERT INTO maintenance_rules (id, shop_id, vehicle_id, job_template_id, interval_months, own_interval,
                                                       last_done_on, version, created_at, updated_at)
                        SELECT gen_random_uuid(), :shop, :car, id, 12, false,
                               current_date - 365 + 14 * (split_part(name, ' ', 1)::int % 2), 0, now(), now() FROM types""")
                .param("shop", owner.shopId())
                .param("kinds", kinds)
                .param("car", car)
                .update();
    }

    private long statementsOf(Session caller, String path, int rows) {
        return statementsOf(caller, path, "id", rows);
    }

    private long statementsOf(Session caller, String path, String field, int rows) {
        Statistics statistics = database.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            assertThat(api.get(path).as(caller).send().expect(200).items(field)).hasSize(rows);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}
