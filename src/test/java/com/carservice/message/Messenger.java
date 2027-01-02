package com.carservice.message;

import com.carservice.common.Ids;
import com.carservice.common.Sha256;
import com.carservice.common.time.SqlTime;
import com.carservice.tenancy.TenantScope;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Runs the two jobs for messages to customers, which do not run by themselves in tests. */
public final class Messenger {

    private static final int MOST_RUNS = 2_000;

    private final MessageJob job;
    private final MessagePlanner planner;
    private final JdbcClient jdbc;
    private final Clock clock;

    Messenger(MessageJob job, MessagePlanner planner, JdbcClient jdbc, Clock clock) {
        this.job = job;
        this.planner = planner;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** What the job does for each shop, only for this one. */
    public void planFor(UUID shop) {
        TenantScope.inShop(shop, () -> planner.plan(shop));
    }

    /** For all shops, until nothing is due. */
    public void send() {
        for (int run = 0; somethingIsDue(); run++) {
            if (run == MOST_RUNS) {
                throw new AssertionError("Something is due and does not leave");
            }
            job.sendDue();
        }
    }

    /** One run of the job, whatever it leaves behind. */
    public void sendOnce() {
        job.sendDue();
    }

    public void planAndSend(UUID shop) {
        planFor(shop);
        send();
    }

    /**
     * A message that has been sent, whatever the time of day.
     *
     * @return the token in its link
     */
    public String sendALink(UUID shop, UUID customer, UUID vehicle) {
        String token = LinkToken.next();
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion,
                            about_on, channel, recipient, status, due_at, expires_at, attempts, parts, link_hash, created_at,
                            sent_at)
                        VALUES (:id, :shop, :customer, :vehicle, 'ROAD_TAX', :vehicle, '2026-01-31/' || left(:hash, 20), '2026-01-31',
                            'EMAIL', 'ana.pop@client.test', 'SENT', :now, :now, 1, 0, :hash, :now, :now)""")
                .param("id", Ids.next())
                .param("shop", shop)
                .param("customer", customer)
                .param("vehicle", vehicle)
                .param("hash", Sha256.hex(token))
                .param("now", SqlTime.utc(clock.instant()))
                .update();
        return token;
    }

    private boolean somethingIsDue() {
        return jdbc.sql("SELECT EXISTS (SELECT FROM customer_messages WHERE status = 'WAITING' AND due_at <= ?)")
                .param(SqlTime.utc(clock.instant()))
                .query(Boolean.class)
                .single();
    }
}
