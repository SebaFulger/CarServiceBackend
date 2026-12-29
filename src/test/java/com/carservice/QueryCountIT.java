package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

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

/** A list must not send the database more statements because it shows more rows. */
@IntegrationTest
class QueryCountIT {

    private static final int ROWS = 6;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private EntityManagerFactory database;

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
