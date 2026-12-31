package com.carservice.appointment;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.error.UniqueRule;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Days on which a colleague cannot be booked, or on which the shop is closed. Those of the shop refuse nothing. */
@Service
class TimeOffService {

    static final int MOST_DAYS = 60;

    private final TimeOffRepository timeOff;
    private final UserRepository users;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final Clock clock;

    TimeOffService(
            TimeOffRepository timeOff, UserRepository users, ShopRepository shops, AuditLog auditLog, Clock clock) {
        this.timeOff = timeOff;
        this.users = users;
        this.shops = shops;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional
    TimeOffResponse create(SignedInUser me, CreateTimeOffRequest request) {
        TimeOffDetails details = request.details();
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        requirePossibleDays(shop, details);
        User mechanic = details.mechanicId() == null ? null : lockMechanic(details.mechanicId());
        TimeOff saved = save(new TimeOff(details, shop.getTimeZone()));
        auditLog.recordChange(me.userId(), AuditAction.CREATED, AuditSubject.APPOINTMENT, saved.getId(), null, details);
        return TimeOffResponse.from(new TimeOffRow(saved, mechanic), shop.getTimeZone());
    }

    /** Locked first, so that a second deletion waits and then finds nothing, instead of failing on the version. */
    @Transactional
    void delete(SignedInUser me, UUID id) {
        TimeOff gone = timeOff.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.TIME_OFF_NOT_FOUND));
        TimeOffDetails details =
                gone.details(shops.findById(me.shopId()).orElseThrow().getTimeZone());
        timeOff.delete(gone);
        auditLog.recordChange(me.userId(), AuditAction.DELETED, AuditSubject.APPOINTMENT, id, details, null);
    }

    /** The rule is that of an appointment, and the field is another one. */
    private TimeOff save(TimeOff added) {
        try {
            return timeOff.saveAndFlush(added);
        } catch (DataIntegrityViolationException e) {
            throw UniqueRule.MECHANIC.isBrokenBy(e) ? ApiException.taken(ErrorCode.MECHANIC_BUSY, "fromDay") : e;
        }
    }

    private User lockMechanic(UUID id) {
        return users.findAndLock(id)
                .filter(User::canBeBooked)
                .orElseThrow(() -> new ApiException(ErrorCode.USER_NOT_FOUND));
    }

    private void requirePossibleDays(Shop shop, TimeOffDetails details) {
        LocalDate toDay = details.toDay();
        if (toDay.isBefore(details.fromDay())
                || toDay.isBefore(shop.today(clock))
                || toDay.isAfter(details.fromDay().plusDays(MOST_DAYS - 1))) {
            throw ApiException.invalidField("toDay", FieldErrorCode.OUT_OF_RANGE);
        }
    }
}
