package com.carservice.customer;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.common.paging.SortDirection;
import com.carservice.requestkey.RequestKeys;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/customers", produces = MediaType.APPLICATION_JSON_VALUE)
class CustomerController {

    private final CustomerService customers;

    CustomerController(CustomerService customers) {
        this.customers = customers;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    PageResponse<CustomerResponse> listCustomers(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(defaultValue = "false") Boolean archived,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size,
            @RequestParam(defaultValue = "NAME") CustomerSort sort,
            @RequestParam(defaultValue = "ASC") SortDirection direction) {
        return customers.list(q, archived, Paging.page(page, size, sort, direction));
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CustomerResponse createCustomer(
            @AuthenticationPrincipal SignedInUser me,
            @RequestHeader(name = RequestKeys.HEADER, required = false) UUID idempotencyKey,
            @Valid @RequestBody CreateCustomerRequest request) {
        return customers.create(me, idempotencyKey, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/{id}")
    @Refuses(404)
    CustomerResponse getCustomer(@PathVariable UUID id) {
        return customers.get(id);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PutMapping("/{id}")
    @Refuses({404, 409})
    CustomerResponse updateCustomer(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateCustomerRequest request) {
        return customers.update(me, id, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping("/{id}/archive")
    @Refuses(404)
    CustomerResponse archiveCustomer(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return customers.archive(me, id);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping("/{id}/restore")
    @Refuses(404)
    CustomerResponse restoreCustomer(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return customers.restore(me, id);
    }
}
