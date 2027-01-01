package com.carservice.admin;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.common.paging.SortDirection;
import com.carservice.tenancy.TenantScope;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/admin/shops", produces = MediaType.APPLICATION_JSON_VALUE)
class AdminShopController {

    private final AdminShopService shops;

    AdminShopController(AdminShopService shops) {
        this.shops = shops;
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @GetMapping
    PageResponse<AdminShopResponse> listShops(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) ShopState state,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size,
            @RequestParam(defaultValue = "CREATED_AT") AdminShopSort sort,
            @RequestParam(defaultValue = "DESC") SortDirection direction) {
        return shops.list(q, state, page, size, sort, direction);
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @GetMapping("/{id}")
    @Refuses(404)
    AdminShopResponse getAdminShop(@PathVariable UUID id) {
        return shops.get(id);
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @PostMapping("/{id}/suspend")
    @Refuses({404, 409})
    AdminShopResponse suspendShop(@PathVariable UUID id, @Valid @RequestBody ChangeShopStateRequest request) {
        return TenantScope.inShop(id, () -> shops.suspend(id, request));
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @PostMapping("/{id}/reactivate")
    @Refuses({404, 409})
    AdminShopResponse reactivateShop(@PathVariable UUID id, @Valid @RequestBody ChangeShopStateRequest request) {
        return TenantScope.inShop(id, () -> shops.reactivate(id, request));
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @PostMapping("/{id}/messages/block")
    @Refuses({404, 409})
    AdminShopResponse blockShopMessages(@PathVariable UUID id, @Valid @RequestBody ChangeShopStateRequest request) {
        return TenantScope.inShop(id, () -> shops.blockMessages(id, request));
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @PostMapping("/{id}/messages/allow")
    @Refuses({404, 409})
    AdminShopResponse allowShopMessages(@PathVariable UUID id, @Valid @RequestBody ChangeShopStateRequest request) {
        return TenantScope.inShop(id, () -> shops.allowMessages(id, request));
    }
}
