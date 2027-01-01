package com.carservice.document;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.time.Days;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the rows of an export. Each method is a short transaction, whatever the client on the other side takes. */
@Service
class ExportReader {

    private static final int MOST_ROWS = 50_000;
    private static final Limit ONE_TOO_MANY = Limit.of(MOST_ROWS + 1);

    /** For the log. */
    private record ExportedFile(ExportKind kind) {}

    private final ExportRepository rows;
    private final ShopRepository shops;
    private final AuditLog auditLog;

    ExportReader(ExportRepository rows, ShopRepository shops, AuditLog auditLog) {
        this.rows = rows;
        this.shops = shops;
        this.auditLog = auditLog;
    }

    @Transactional
    ExportStart startCustomers(SignedInUser me) {
        return start(me, ExportKind.CUSTOMERS, rows.findCustomers(ONE_TOO_MANY));
    }

    @Transactional
    ExportStart startVehicles(SignedInUser me) {
        return start(me, ExportKind.VEHICLES, rows.findVehicles(ONE_TOO_MANY));
    }

    @Transactional
    ExportStart startServiceRecords(SignedInUser me, @Nullable LocalDate from, @Nullable LocalDate to) {
        Days.requireInOrder(from, to);
        return start(me, ExportKind.SERVICE_RECORDS, rows.findServiceRecords(from, to, ONE_TOO_MANY));
    }

    @Transactional(readOnly = true)
    List<CustomerRow> readCustomers(List<UUID> ids) {
        return rows.readCustomers(ids);
    }

    @Transactional(readOnly = true)
    List<VehicleRow> readVehicles(List<UUID> ids) {
        return rows.readVehicles(ids);
    }

    @Transactional(readOnly = true)
    List<ServiceRecordRow> readServiceRecords(List<UUID> ids) {
        return rows.readServiceRecords(ids);
    }

    /** Logged before the first row leaves, because nobody can take back what is out. */
    private ExportStart start(SignedInUser me, ExportKind kind, List<UUID> ids) {
        if (ids.size() > MOST_ROWS) {
            throw new ApiException(ErrorCode.EXPORT_TOO_LARGE);
        }
        auditLog.recordChange(
                me.userId(), AuditAction.EXPORTED, AuditSubject.SHOP, me.shopId(), null, new ExportedFile(kind));
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        return new ExportStart(ids, shop.getLanguage(), shop.getTimeZone());
    }
}
