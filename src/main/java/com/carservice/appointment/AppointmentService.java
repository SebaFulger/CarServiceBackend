package com.carservice.appointment;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.time.Days;
import com.carservice.customer.CustomerRepository;
import com.carservice.requestkey.KeyedOperation;
import com.carservice.requestkey.RequestKeys;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.MechanicSummary;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The calendar of a shop. Whether a mechanic is free is decided by the database alone. The lock on the mechanic only makes
 * two bookings take turns, see {@link BusyMechanics}.
 */
@Service
public class AppointmentService {

    static final int MOST_DAYS = 366;
    private static final int MOST_APPOINTMENTS = 1_000;
    private static final int MOST_TIME_OFF = 1_000;
    private static final int MOST_MECHANICS = 200;
    private static final int YEARS_AHEAD = 2;
    private static final Duration CONTACT_KEPT_FOR = Duration.ofDays(30);

    private final AppointmentRepository appointments;
    private final TimeOffRepository timeOff;
    private final UserRepository users;
    private final CustomerRepository customers;
    private final VehicleRepository vehicles;
    private final ShopRepository shops;
    private final RequestKeys requestKeys;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    AppointmentService(
            AppointmentRepository appointments,
            TimeOffRepository timeOff,
            UserRepository users,
            CustomerRepository customers,
            VehicleRepository vehicles,
            ShopRepository shops,
            RequestKeys requestKeys,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.appointments = appointments;
        this.timeOff = timeOff;
        this.users = users;
        this.customers = customers;
        this.vehicles = vehicles;
        this.shops = shops;
        this.requestKeys = requestKeys;
        this.auditLog = auditLog;
        this.events = events;
        this.clock = clock;
    }

    /** @param mechanicId and vehicleId null for all */
    @Transactional(readOnly = true)
    CalendarResponse calendar(
            SignedInUser me, LocalDate from, LocalDate to, @Nullable UUID mechanicId, @Nullable UUID vehicleId) {
        Days.requirePeriod(from, to, MOST_DAYS);
        ZoneId zone = zoneOf(me.shopId());
        Slot days = Slot.ofDays(from, to, zone);
        Slot reachingInto = Slot.ofDays(from.minusDays(TimeOffService.MOST_DAYS), from, zone);
        List<AppointmentRow> visits = appointments.findRows(
                days.startsAt(), days.endsAt(), mechanicId, vehicleId, Limit.of(MOST_APPOINTMENTS + 1));
        List<TimeOffRow> away = timeOff.findRows(
                reachingInto.startsAt(), days.startsAt(), days.endsAt(), mechanicId, Limit.of(MOST_TIME_OFF + 1));
        List<User> mechanics = users.findMechanics(Limit.of(MOST_MECHANICS + 1));
        return new CalendarResponse(
                visits.size() <= MOST_APPOINTMENTS
                        && away.size() <= MOST_TIME_OFF
                        && mechanics.size() <= MOST_MECHANICS,
                visits.stream()
                        .limit(MOST_APPOINTMENTS)
                        .map(row -> AppointmentResponse.from(row, zone))
                        .toList(),
                away.stream()
                        .limit(MOST_TIME_OFF)
                        .map(row -> TimeOffResponse.from(row, zone))
                        .toList(),
                mechanics.stream()
                        .limit(MOST_MECHANICS)
                        .map(MechanicSummary::from)
                        .toList());
    }

    @Transactional(readOnly = true)
    AppointmentResponse get(SignedInUser me, UUID id) {
        return appointments
                .findRow(id)
                .map(row -> AppointmentResponse.from(row, zoneOf(me.shopId())))
                .orElseThrow(AppointmentService::notFound);
    }

    /** For an export of the customer, by start. */
    @Transactional(readOnly = true)
    public List<UUID> findOfCustomer(UUID customerId, Limit limit) {
        return appointments.findIdsOfCustomer(customerId, limit);
    }

    /** By start. Without those that are gone. */
    @Transactional(readOnly = true)
    public List<AppointmentResponse> read(UUID shopId, Collection<UUID> ids) {
        ZoneId zone = zoneOf(shopId);
        return appointments.findRows(ids).stream()
                .map(row -> AppointmentResponse.from(row, zone))
                .toList();
    }

    @Transactional
    AppointmentResponse create(SignedInUser me, @Nullable UUID requestKey, CreateAppointmentRequest request) {
        return get(
                me,
                requestKeys.once(me, requestKey, KeyedOperation.CREATE_APPOINTMENT, () -> add(me, request.details())));
    }

    private UUID add(SignedInUser me, AppointmentDetails sent) {
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        ZoneId zone = shop.getTimeZone();
        requireSomebody(sent);
        requirePossibleDay(shop, sent.day());
        // Refuses times that cannot be, before anything is locked.
        sent.slot(zone);
        requireMechanic(sent.mechanicId(), lockUser(sent.mechanicId()));
        AppointmentDetails details = sent.vehicleId() == null
                ? sent
                : sent.withContact(null, null)
                        .withVehicle(
                                sent.vehicleId(), lockVehicle(sent.vehicleId()).getCustomerId());
        UUID id = appointments.saveAndFlush(new Appointment(details, zone)).getId();
        auditLog.recordChange(me.userId(), AuditAction.CREATED, AuditSubject.APPOINTMENT, id, null, details);
        events.publishEvent(new AppointmentSaved(me.shopId(), id));
        tellColleagues(me, id, null, details, zone);
        return id;
    }

    @Transactional
    AppointmentResponse update(SignedInUser me, UUID id, UpdateAppointmentRequest request) {
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        ZoneId zone = shop.getTimeZone();
        AppointmentDetails sent = request.details();
        requireSomebody(sent);
        sent.slot(zone);
        if (!appointments.existsById(id)) {
            throw notFound();
        }
        // Of two mechanics only the new one: nobody has to wait to become free.
        Optional<User> mechanic = lockUser(sent.mechanicId());
        // A message about the appointment names its customer. An erasure of theirs must not be in the middle of it.
        appointments.findCustomer(id).ifPresent(customers::findAndLockShared);
        Vehicle vehicle = sent.vehicleId() == null ? null : lockVehicle(sent.vehicleId());
        Appointment appointment = appointments.findAndLock(id).orElseThrow(AppointmentService::notFound);
        appointment.requireVersion(request.version());
        AppointmentDetails before = appointment.details(zone);
        AppointmentDetails after = follow(before, sent, vehicle);
        if (!after.day().equals(before.day())) {
            requirePossibleDay(shop, after.day());
        }
        // A colleague who has left stays on what was theirs, but cannot be put on anything.
        if (!Objects.equals(after.mechanicId(), before.mechanicId())) {
            requireMechanic(after.mechanicId(), mechanic);
        }
        if (!after.equals(before)) {
            appointment.change(after, zone);
            appointments.saveAndFlush(appointment);
            auditLog.recordChange(me.userId(), AuditAction.UPDATED, AuditSubject.APPOINTMENT, id, before, after);
            events.publishEvent(new AppointmentSaved(me.shopId(), id));
            tellColleagues(me, id, before, after, zone);
        }
        return get(me, id);
    }

    /** Only what changes the day of a mechanic, and is still to come. */
    private void tellColleagues(
            SignedInUser me, UUID id, @Nullable AppointmentDetails before, AppointmentDetails after, ZoneId zone) {
        boolean over = !after.slot(zone).endsAt().isAfter(clock.instant())
                || after.status() == AppointmentStatus.DONE
                || after.status() == AppointmentStatus.NO_SHOW;
        var planned = new VisitPlanned(
                me.shopId(),
                id,
                me.userId(),
                before == null ? null : before.expectedMechanic(),
                after.expectedMechanic());
        if (!over
                && (planned.isForSomebodyElse()
                        || planned.mechanicNow() != null && after.isAtAnotherTimeOrForAnotherCar(before))) {
            events.publishEvent(planned);
        }
    }

    /** In all shops at once. No erasure finds these names, because there is no customer, nor why a colleague was away. */
    @Transactional
    public int forgetOldContacts() {
        Instant before = clock.instant().minus(CONTACT_KEPT_FOR);
        return appointments.forgetContactsBefore(before) + timeOff.forgetNotesBefore(before);
    }

    /**
     * With the customer and the job of before, as long as it is the same vehicle. Another one brings its customer, and the
     * job was not done on it.
     */
    private static AppointmentDetails follow(
            AppointmentDetails before, AppointmentDetails sent, @Nullable Vehicle vehicle) {
        boolean same = Objects.equals(before.vehicleId(), sent.vehicleId());
        AppointmentDetails after = sent.withJob(same ? before.serviceRecordId() : null, sent.status());
        return vehicle == null
                ? after
                : after.withContact(before.contactName(), before.contactPhone())
                        .withVehicle(vehicle.getId(), same ? before.customerId() : vehicle.getCustomerId());
    }

    private Optional<User> lockUser(@Nullable UUID id) {
        return id == null ? Optional.empty() : users.findAndLock(id);
    }

    /** One of those that the calendar has a column for. */
    private static void requireMechanic(@Nullable UUID id, Optional<User> found) {
        if (id != null && found.filter(User::canBeBooked).isEmpty()) {
            throw new ApiException(ErrorCode.USER_NOT_FOUND);
        }
    }

    /** Locked, so that it is not deleted, and keeps its customer, while it is being booked. */
    private Vehicle lockVehicle(UUID id) {
        return vehicles.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
    }

    private static void requireSomebody(AppointmentDetails sent) {
        if (sent.vehicleId() == null && sent.contactName() == null) {
            throw ApiException.invalidField("contactName", FieldErrorCode.REQUIRED);
        }
    }

    private void requirePossibleDay(Shop shop, LocalDate day) {
        LocalDate today = shop.today(clock);
        if (day.isBefore(today) || day.isAfter(today.plusYears(YEARS_AHEAD))) {
            throw ApiException.invalidField("day", FieldErrorCode.OUT_OF_RANGE);
        }
    }

    private ZoneId zoneOf(UUID shopId) {
        return shops.findById(shopId).orElseThrow().getTimeZone();
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.APPOINTMENT_NOT_FOUND);
    }
}
