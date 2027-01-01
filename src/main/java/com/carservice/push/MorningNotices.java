package com.carservice.push;

import com.carservice.user.User;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Who has had the notification of the morning. Read-only colleagues never get one. */
interface MorningNotices extends Repository<User, UUID> {

    @Query("select new com.carservice.push.EarlyColleague(u.id, u.role) from User u where " + WAITS + " order by u.id")
    List<EarlyColleague> findWaiting(LocalDate today);

    /**
     * In a transaction of its own, before anything is sent: of two instances only one changes the row, and whatever happens
     * afterwards nobody hears it twice. The version stays, or an owner who is editing this colleague would be refused.
     *
     * @return 1 for whoever has changed it, and has to send
     */
    @Transactional
    @Modifying
    @Query("update User u set u.morningNoticeOn = :today where u.id = :id and " + WAITS)
    int moveOn(UUID id, LocalDate today);

    String WAITS = """
            u.active and u.deletedAt is null and u.role <> com.carservice.tenancy.Role.READ_ONLY
            and (u.morningNoticeOn is null or u.morningNoticeOn < :today)""";
}
