package com.carservice.document;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/share-links", produces = MediaType.APPLICATION_JSON_VALUE)
class ShareLinkController {

    private final ShareLinkService links;

    ShareLinkController(ShareLinkService links) {
        this.links = links;
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @GetMapping
    PageResponse<ShareLinkResponse> listShareLinks(
            @RequestParam UUID vehicleId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        return links.list(vehicleId, PageRequest.of(page, size));
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses(404)
    NewShareLinkResponse createShareLink(
            @AuthenticationPrincipal SignedInUser me, @Valid @RequestBody CreateShareLinkRequest request) {
        return links.create(me, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void deleteShareLink(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        links.delete(me, id);
    }
}
