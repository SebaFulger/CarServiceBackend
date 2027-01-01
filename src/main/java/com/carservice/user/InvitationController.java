package com.carservice.user;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.common.paging.SortDirection;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.PermitAll;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Invitations as owners see them, and what the link in the email does. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class InvitationController {

    private final InvitationService invitations;
    private final InvitationLinkService links;

    InvitationController(InvitationService invitations, InvitationLinkService links) {
        this.invitations = invitations;
        this.links = links;
    }

    @RolesAllowed("OWNER")
    @GetMapping("/invitations")
    PageResponse<InvitationResponse> listInvitations(
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        return invitations.list(Paging.page(page, size, () -> "createdAt", SortDirection.DESC));
    }

    @RolesAllowed("OWNER")
    @PostMapping("/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses({409, 429})
    InvitationResponse inviteUser(
            @AuthenticationPrincipal SignedInUser me, @Valid @RequestBody InviteUserRequest request) {
        return invitations.invite(me, request);
    }

    @RolesAllowed("OWNER")
    @DeleteMapping("/invitations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void withdrawInvitation(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        invitations.withdraw(me, id);
    }

    @PermitAll
    @PostMapping("/auth/invitations/lookup")
    @Refuses(404)
    InvitationPreviewResponse lookUpInvitation(@Valid @RequestBody LookUpInvitationRequest request) {
        return links.lookUp(request.token());
    }

    @PermitAll
    @PostMapping("/auth/invitations/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses({404, 409})
    void acceptInvitation(@Valid @RequestBody AcceptInvitationRequest request) {
        links.accept(request);
    }
}
