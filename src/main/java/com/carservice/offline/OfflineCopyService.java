package com.carservice.offline;

import com.carservice.appointment.AppointmentService;
import com.carservice.common.Turns;
import com.carservice.common.stream.Destination;
import com.carservice.common.stream.Parts;
import com.carservice.common.stream.UntilDeadline;
import com.carservice.jobtemplate.JobTemplateService;
import com.carservice.tenancy.SignedInUser;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the copy that a phone keeps, some rows at a time, like an export: between two parts there is neither a
 * transaction nor a connection to the database, so a phone on a slow connection costs a thread and little memory.
 */
@Service
class OfflineCopyService {

    private static final int VEHICLES_AT_ONCE = 200;

    /** With all their lines and the longest texts, these are about a megabyte. */
    private static final int JOBS_AT_ONCE = 25;

    private static final int APPOINTMENTS_AT_ONCE = 200;

    private final OfflineCopyReader reader;
    private final JobTemplateService templates;
    private final AppointmentService appointments;
    private final JsonMapper json;
    private final OfflineProperties settings;
    private final Clock clock;
    private final Turns turns;

    OfflineCopyService(
            OfflineCopyReader reader,
            JobTemplateService templates,
            AppointmentService appointments,
            JsonMapper json,
            OfflineProperties settings,
            Clock clock) {
        this.reader = reader;
        this.templates = templates;
        this.appointments = appointments;
        this.json = json;
        this.settings = settings;
        this.clock = clock;
        this.turns = new Turns(settings.copiesAtOnce(), settings.copiesPerShop(), settings.turnTimeout());
    }

    /** Another text as soon as anything in the copy is different. Costs no turn: most phones ask and have it already. */
    String stateOf(SignedInUser me) {
        return reader.stateOf(me.shopId());
    }

    void write(SignedInUser me, Destination destination) throws IOException {
        try (var turn = turns.take(me.shopId())) {
            Instant deadline = clock.instant().plus(settings.longestCopy());
            OfflineCopyStart start = reader.start(me.shopId());
            var copy = new OfflineCopy(
                    start.complete(),
                    new Parts<>(start.vehicles(), VEHICLES_AT_ONCE, reader::readVehicles),
                    new Parts<>(start.serviceRecords(), JOBS_AT_ONCE, reader::readServiceRecords),
                    new Parts<>(start.jobTemplates(), JOBS_AT_ONCE, templates::read),
                    new Parts<>(
                            start.appointments(), APPOINTMENTS_AT_ONCE, ids -> appointments.read(me.shopId(), ids)));
            json.writeValue(new UntilDeadline(destination.open(), clock, deadline), copy);
        } catch (JacksonIOException e) {
            // The phone is gone or too slow. Everything else that fails is unexpected.
            throw e.getCause();
        }
    }
}
