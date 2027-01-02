package com.carservice.jobtemplate;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface JobTemplateRepository extends Repository<JobTemplate, UUID> {

    JobTemplate saveAndFlush(JobTemplate template);

    void delete(JobTemplate template);

    Optional<JobTemplate> findById(UUID id);

    Page<JobTemplate> findAll(Pageable page);

    List<JobTemplate> findByIdInOrderByNameAscIdAsc(Collection<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from JobTemplate t where t.id = :id")
    Optional<JobTemplate> findAndLock(UUID id);

    /** Until this transaction is over, nobody changes or deletes them. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select t from JobTemplate t where t.id in :ids order by t.id")
    List<JobTemplate> findAndLockShared(Collection<UUID> ids);
}
