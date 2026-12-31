package com.carservice.jobtemplate;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.shop.ShopCurrencyChanging;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobTemplateService {

    private final JobTemplateRepository templates;
    private final JobTemplateLineRepository lines;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    JobTemplateService(
            JobTemplateRepository templates,
            JobTemplateLineRepository lines,
            ShopRepository shops,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.templates = templates;
        this.lines = lines;
        this.shops = shops;
        this.auditLog = auditLog;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<JobTemplateResponse> list(Pageable page) {
        Page<JobTemplate> found = templates.findAll(page);
        Map<UUID, List<TemplateLine>> linesOf = linesOf(found.getContent());
        return PageResponse.from(found.map(
                template -> JobTemplateResponse.from(template, linesOf.getOrDefault(template.getId(), List.of()))));
    }

    /** By name. Without those that are gone. */
    @Transactional(readOnly = true)
    public List<JobTemplateResponse> read(Collection<UUID> ids) {
        List<JobTemplate> found = templates.findByIdInOrderByNameAscIdAsc(ids);
        Map<UUID, List<TemplateLine>> linesOf = linesOf(found);
        return found.stream()
                .map(template -> JobTemplateResponse.from(template, linesOf.getOrDefault(template.getId(), List.of())))
                .toList();
    }

    /** How often each of these comes back, without those that are gone. They stay so until the caller's transaction is over. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, MaintenanceInterval> findAndLockIntervals(Collection<UUID> ids) {
        return ids.isEmpty()
                ? Map.of()
                : templates.findAndLockShared(ids).stream()
                        .collect(Collectors.toMap(JobTemplate::getId, JobTemplate::maintenance));
    }

    @Transactional(readOnly = true)
    JobTemplateResponse get(UUID id) {
        return JobTemplateResponse.from(find(id), linesOf(id));
    }

    @Transactional
    JobTemplateResponse create(SignedInUser me, CreateJobTemplateRequest request) {
        keepTheCurrencyWhileSaving(me);
        JobTemplateDetails details = request.details();
        JobTemplate template = templates.saveAndFlush(new JobTemplate(details));
        addLines(template.getId(), details.lines());
        logChange(me, AuditAction.CREATED, template.getId(), null, details);
        return JobTemplateResponse.from(template, details.lines());
    }

    @Transactional
    JobTemplateResponse update(SignedInUser me, UUID id, UpdateJobTemplateRequest request) {
        keepTheCurrencyWhileSaving(me);
        JobTemplate template = find(id);
        template.requireVersion(request.version());
        JobTemplateDetails before = template.details(linesOf(id));
        JobTemplateDetails after = request.details(before.maintenance());
        if (!after.equals(before)) {
            template.updateDetails(after, clock.instant());
            // Before its lines: someone who saves at the same moment waits here, and then fails on the version.
            templates.saveAndFlush(template);
            lines.deleteAllOf(id);
            addLines(id, after.lines());
            logChange(me, AuditAction.UPDATED, id, before, after);
        }
        return JobTemplateResponse.from(template, after.lines());
    }

    /** Locked first, so that a second deletion waits and then finds nothing, instead of failing on the version. */
    @Transactional
    void delete(SignedInUser me, UUID id) {
        JobTemplate template = templates.findAndLock(id).orElseThrow(JobTemplateService::notFound);
        logChange(me, AuditAction.DELETED, id, template.details(linesOf(id)), null);
        templates.delete(template);
        events.publishEvent(new JobTemplateDeleted(id));
    }

    /** Part of the transaction that changes the currency, which has locked the shop. */
    @EventListener
    void keepTheCurrencyOfItsPrices(ShopCurrencyChanging event) {
        if (lines.existsWithPrice()) {
            throw new ApiException(ErrorCode.CURRENCY_LOCKED);
        }
    }

    /** Otherwise a price could end up in a currency it was not typed in. */
    private void keepTheCurrencyWhileSaving(SignedInUser me) {
        shops.findAndLockShared(me.shopId()).orElseThrow();
    }

    private void addLines(UUID id, List<TemplateLine> added) {
        lines.saveAll(IntStream.range(0, added.size())
                .mapToObj(position -> new JobTemplateLine(id, position, added.get(position)))
                .toList());
    }

    private Map<UUID, List<TemplateLine>> linesOf(List<JobTemplate> several) {
        List<UUID> ids = several.stream().map(JobTemplate::getId).toList();
        return lines.findByJobTemplateIdInOrderByPosition(ids).stream()
                .collect(Collectors.groupingBy(
                        JobTemplateLine::getJobTemplateId,
                        Collectors.mapping(JobTemplateLine::content, Collectors.toList())));
    }

    private List<TemplateLine> linesOf(UUID id) {
        return lines.findByJobTemplateIdInOrderByPosition(List.of(id)).stream()
                .map(JobTemplateLine::content)
                .toList();
    }

    private void logChange(
            SignedInUser me,
            AuditAction action,
            UUID id,
            @Nullable JobTemplateDetails before,
            @Nullable JobTemplateDetails after) {
        auditLog.recordChange(me.userId(), action, AuditSubject.JOB_TEMPLATE, id, before, after);
    }

    private JobTemplate find(UUID id) {
        return templates.findById(id).orElseThrow(JobTemplateService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.JOB_TEMPLATE_NOT_FOUND);
    }
}
