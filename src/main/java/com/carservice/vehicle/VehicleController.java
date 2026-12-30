package com.carservice.vehicle;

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
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping(path = "/api/v1/vehicles", produces = MediaType.APPLICATION_JSON_VALUE)
class VehicleController {

    private final VehicleService vehicles;

    VehicleController(VehicleService vehicles) {
        this.vehicles = vehicles;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    PageResponse<VehicleResponse> listVehicles(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size,
            @RequestParam(defaultValue = "CREATED_AT") VehicleSort sort,
            @RequestParam(defaultValue = "DESC") SortDirection direction) {
        return vehicles.list(q, customerId, Paging.page(page, size, sort, direction));
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses({404, 409})
    VehicleResponse createVehicle(
            @AuthenticationPrincipal SignedInUser me,
            @RequestHeader(name = RequestKeys.HEADER, required = false) UUID idempotencyKey,
            @Valid @RequestBody CreateVehicleRequest request) {
        return vehicles.create(me, idempotencyKey, request);
    }

    /** A POST only because of the VIN, which must not be in an address. */
    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping("/vin-check")
    VinCheckResponse checkVin(@Valid @RequestBody VinCheckRequest request) {
        return vehicles.checkVin(request);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/{id}")
    @Refuses(404)
    VehicleResponse getVehicle(@PathVariable UUID id) {
        return vehicles.get(id);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PutMapping("/{id}")
    @Refuses({404, 409})
    VehicleResponse updateVehicle(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateVehicleRequest request) {
        return vehicles.update(me, id, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PutMapping("/{id}/customer")
    @Refuses({404, 409})
    VehicleResponse changeVehicleCustomer(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @Valid @RequestBody ChangeVehicleCustomerRequest request) {
        return vehicles.changeCustomer(me, id, request);
    }

    @RolesAllowed("OWNER")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void deleteVehicle(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        vehicles.delete(me, id);
    }
}
