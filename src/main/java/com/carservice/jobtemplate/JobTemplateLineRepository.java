package com.carservice.jobtemplate;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface JobTemplateLineRepository extends Repository<JobTemplateLine, UUID> {

    List<JobTemplateLine> saveAll(Iterable<JobTemplateLine> lines);

    /** Those of one template follow each other in their order. */
    List<JobTemplateLine> findByJobTemplateIdInOrderByPosition(Collection<UUID> jobTemplateIds);

    @Modifying
    @Query("delete from JobTemplateLine l where l.jobTemplateId = :jobTemplateId")
    void deleteAllOf(UUID jobTemplateId);

    /** Whether a template that is still in use has a price. */
    @Query("""
            select count(l) > 0 from JobTemplateLine l join JobTemplate t on t.id = l.jobTemplateId
            where l.unitPrice is not null""")
    boolean existsWithPrice();
}
