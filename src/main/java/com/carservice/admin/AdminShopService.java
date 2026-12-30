package com.carservice.admin;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.SortDirection;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Locks shops out and lets them back in. The caller has opened the scope of the shop, whose owners find each change in
 * their log. Asked for what is already so, nothing changes and nothing is logged.
 */
@Service
class AdminShopService {

    private final AdminShops shops;
    private final AuditLog auditLog;

    AdminShopService(AdminShops shops, AuditLog auditLog) {
        this.shops = shops;
        this.auditLog = auditLog;
    }

    @Transactional(readOnly = true)
    PageResponse<AdminShopResponse> list(
            @Nullable String text,
            @Nullable ShopState state,
            int page,
            int size,
            AdminShopSort sort,
            SortDirection direction) {
        return PageResponse.from(shops.findAll(text, state, page, size, sort, direction));
    }

    /** A closed shop stays closed. */
    @Transactional
    AdminShopResponse suspend(UUID id, ChangeShopStateRequest request) {
        if (!lock(id, request).suspended()) {
            shops.suspend(id);
            auditLog.recordByPlatformAdmin(AuditAction.SUSPENDED, AuditSubject.SHOP, id, request.reason());
        }
        return shops.get(id);
    }

    @Transactional
    AdminShopResponse reactivate(UUID id, ChangeShopStateRequest request) {
        if (lock(id, request).suspended()) {
            shops.reactivate(id);
            auditLog.recordByPlatformAdmin(AuditAction.REACTIVATED, AuditSubject.SHOP, id, request.reason());
        }
        return shops.get(id);
    }

    private AdminShops.State lock(UUID id, ChangeShopStateRequest request) {
        AdminShops.State shop = shops.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.SHOP_NOT_FOUND));
        if (shop.version() != request.version()) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
        return shop;
    }
}
