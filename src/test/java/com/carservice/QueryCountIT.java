package com.carservice;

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

    private long statementsOf(Session caller, String path, int rows) {
        Statistics statistics = database.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            assertThat(api.get(path).as(caller).send().expect(200).items("id")).hasSize(rows);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}
