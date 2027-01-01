package com.carservice.appointment;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface TimeOffRepository extends Repository<TimeOff, UUID> {

    TimeOff saveAndFlush(TimeOff timeOff);

    void delete(TimeOff timeOff);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TimeOff t where t.id = :id")
    Optional<TimeOff> findAndLock(UUID id);

    @Query("""
            select new com.carservice.appointment.TimeOffRow(t, u)
            from TimeOff t left join User u on u.id = t.mechanicId
            where t.id = :id""")
    Optional<TimeOffRow> findRow(UUID id);

    /**
     * What reaches into the time between two moments, by start. That of a colleague together with that of the whole shop.
     *
     * @param earliest when the longest one that still does can have begun, so that the index leaves out all before it
     * @param mechanicId null for everybody
     */
    @Query("""
            select new com.carservice.appointment.TimeOffRow(t, u)
            from TimeOff t left join User u on u.id = t.mechanicId
            where t.startsAt >= :earliest and t.startsAt < :to and t.endsAt > :from
              and (t.mechanicId is null or t.mechanicId = coalesce(:mechanicId, t.mechanicId))
            order by t.startsAt, t.id""")
    List<TimeOffRow> findRows(Instant earliest, Instant from, Instant to, @Nullable UUID mechanicId, Limit limit);

    /**
     * @param earliest as above
     * @param mechanicId null for that of the whole shop
     */
    @Query("""
            select count(t) > 0 from TimeOff t
            where t.startsAt >= :earliest and t.startsAt <= :now and t.endsAt > :now
              and t.mechanicId is not distinct from :mechanicId""")
    boolean existsAt(Instant earliest, Instant now, @Nullable UUID mechanicId);

    /** Why somebody was away is often about their health. */
    @Modifying
    @Query("update TimeOff t set t.notes = null where t.endsAt < :before and t.notes is not null")
    int forgetNotesBefore(Instant before);

    /** The database deletes them for good, like every other time off that is deleted (V20). */
    @Modifying
    @Query("delete from TimeOff t where t.mechanicId = :mechanicId")
    void deleteAllOf(UUID mechanicId);
}
