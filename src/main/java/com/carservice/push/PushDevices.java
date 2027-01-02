package com.carservice.push;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.time.SqlTime;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where phones get their messages. The table belongs to sessions and to no shop: two people of two shops may use one phone
 * after each other. A trigger deletes the row when its session ends, whoever ends it.
 */
@Component
class PushDevices {

    /** Of one person. Nobody has more phones, and nobody can make us send thousands of messages for one event. */
    private static final int MOST_PHONES = 10;

    private final JdbcClient jdbc;
    private final OpenSessionRepository sessions;
    private final Clock clock;

    PushDevices(JdbcClient jdbc, OpenSessionRepository sessions, Clock clock) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.clock = clock;
    }

    /**
     * The phone that has this address now belongs to this session and to no other. The lock on the address is for two
     * people who sign in on it at the same moment: without it the second insert would meet the row of the first.
     *
     * <p>The session is locked before any phone, in the order of whatever deletes sessions, or the two could wait for each
     * other. If it has ended since the request came in, the answer is what the next request would get.
     */
    @Transactional
    void register(SignedInUser me, PushDeviceRequest device) {
        sessions.findAndLockShared(me.sessionId()).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:token, 0))")
                .param("token", device.token())
                .query()
                .listOfRows();
        jdbc.sql("DELETE FROM push_devices WHERE token = :token AND session_id <> :sessionId")
                .param("token", device.token())
                .param("sessionId", me.sessionId())
                .update();
        jdbc.sql("""
                        INSERT INTO push_devices (session_id, user_id, platform, token, updated_at)
                        VALUES (:sessionId, :userId, :platform, :token, :now)
                        ON CONFLICT (session_id) DO UPDATE
                           SET platform = excluded.platform, token = excluded.token, updated_at = excluded.updated_at""")
                .param("sessionId", me.sessionId())
                .param("userId", me.userId())
                .param("platform", device.platform().name())
                .param("token", device.token())
                .param("now", SqlTime.utc(clock.instant()))
                .update();
    }

    List<PushDevice> findOf(UUID userId) {
        return jdbc.sql("""
                        SELECT session_id, platform, token FROM push_devices
                         WHERE user_id = :userId ORDER BY updated_at DESC LIMIT :most""")
                .param("userId", userId)
                .param("most", MOST_PHONES)
                .query(PushDevice.class)
                .list();
    }

    void forgetPhoneOf(UUID sessionId) {
        jdbc.sql("DELETE FROM push_devices WHERE session_id = :sessionId")
                .param("sessionId", sessionId)
                .update();
    }

    /** Unless the session has got another address in the meantime. */
    void forget(PushDevice gone) {
        jdbc.sql("DELETE FROM push_devices WHERE session_id = :sessionId AND token = :token")
                .param("sessionId", gone.sessionId())
                .param("token", gone.token())
                .update();
    }
}
