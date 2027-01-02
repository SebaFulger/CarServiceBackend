package com.carservice.user;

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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
class UserController {

    private final UserService users;

    UserController(UserService users) {
        this.users = users;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/me")
    CurrentUserResponse getCurrentUser(@AuthenticationPrincipal SignedInUser me) {
        return users.getCurrent(me);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @PutMapping("/me")
    @Refuses(409)
    CurrentUserResponse updateCurrentUser(
            @AuthenticationPrincipal SignedInUser me, @Valid @RequestBody UpdateCurrentUserRequest request) {
        return users.updateCurrent(me, request);
    }

    @RolesAllowed("OWNER")
    @GetMapping
    PageResponse<UserResponse> listUsers(
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size,
            @RequestParam(defaultValue = "FULL_NAME") UserSort sort,
            @RequestParam(defaultValue = "ASC") SortDirection direction) {
        return users.list(Paging.page(page, size, sort, direction));
    }

    @RolesAllowed("OWNER")
    @GetMapping("/{id}")
    @Refuses(404)
    UserResponse getUser(@PathVariable UUID id) {
        return users.get(id);
    }

    @RolesAllowed("OWNER")
    @PutMapping("/{id}")
    @Refuses({404, 409})
    UserResponse updateUser(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateUserRequest request) {
        return users.update(me, id, request);
    }

    @RolesAllowed("OWNER")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses({404, 409})
    void deleteUser(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        users.remove(me, id);
    }
}
