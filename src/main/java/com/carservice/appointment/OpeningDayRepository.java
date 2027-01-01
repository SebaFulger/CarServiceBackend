package com.carservice.appointment;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface OpeningDayRepository extends Repository<OpeningDay, UUID> {

    void saveAll(Iterable<OpeningDay> days);

    /** At most seven. */
    List<OpeningDay> findAllByOrderByWeekday();

    @Modifying
    @Query("delete from OpeningDay")
    void deleteAll();
}
