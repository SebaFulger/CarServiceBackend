package com.carservice.jobtemplate;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.common.paging.SortDirection;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/job-templates", produces = MediaType.APPLICATION_JSON_VALUE)
class JobTemplateController {

    private final JobTemplateService templates;

    JobTemplateController(JobTemplateService templates) {
        this.templates = templates;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    PageResponse<JobTemplateResponse> listJobTemplates(
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        return templates.list(Paging.page(page, size, () -> "name", SortDirection.ASC));
    }

    @RolesAllowed("OWNER")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses(409)
    JobTemplateResponse createJobTemplate(
            @AuthenticationPrincipal SignedInUser me, @Valid @RequestBody CreateJobTemplateRequest request) {
        return templates.create(me, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/{id}")
    @Refuses(404)
    JobTemplateResponse getJobTemplate(@PathVariable UUID id) {
        return templates.get(id);
    }

    @RolesAllowed("OWNER")
    @PutMapping("/{id}")
    @Refuses({404, 409})
    JobTemplateResponse updateJobTemplate(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateJobTemplateRequest request) {
        return templates.update(me, id, request);
    }

    @RolesAllowed("OWNER")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void deleteJobTemplate(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        templates.delete(me, id);
    }
}
