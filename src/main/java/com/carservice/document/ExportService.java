package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.Turns;
import com.carservice.common.stream.Destination;
import com.carservice.common.stream.Parts;
import com.carservice.common.stream.UntilDeadline;
import com.carservice.tenancy.SignedInUser;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes files, some rows at a time. Between two parts there is neither a transaction nor a connection to the
 * database, so a slow client costs a thread and little memory. Whoever reads for minutes is cut off.
 */
@Service
class ExportService {

    private static final int ROWS_AT_ONCE = 500;

    /** With all their lines and the longest texts, these are some four megabytes. */
    private static final int JOBS_AT_ONCE = 100;

    private final ExportReader reader;
    private final CustomerExportReader customers;
    private final DocumentTexts texts;
    private final JsonMapper json;
    private final DocumentProperties settings;
    private final Clock clock;
    private final Turns turns;

    ExportService(
            ExportReader reader,
            CustomerExportReader customers,
            DocumentTexts texts,
            JsonMapper json,
            DocumentProperties settings,
            Clock clock) {
        this.reader = reader;
        this.customers = customers;
        this.texts = texts;
        this.json = json;
        this.settings = settings;
        this.clock = clock;
        this.turns = new Turns(settings.exportsAtOnce(), settings.exportsPerShop(), settings.turnTimeout());
    }

    /** @param language null for the one of the shop */
    void customers(SignedInUser me, @Nullable Language language, Destination destination) throws IOException {
        write(me, language, () -> reader.startCustomers(me), CustomerRow.COLUMNS, reader::readCustomers, destination);
    }

    /** @param language null for the one of the shop */
    void vehicles(SignedInUser me, @Nullable Language language, Destination destination) throws IOException {
        write(me, language, () -> reader.startVehicles(me), VehicleRow.COLUMNS, reader::readVehicles, destination);
    }

    /** @param language null for the one of the shop */
    void serviceRecords(
            SignedInUser me,
            @Nullable Language language,
            @Nullable LocalDate from,
            @Nullable LocalDate to,
            Destination destination)
            throws IOException {
        write(
                me,
                language,
                () -> reader.startServiceRecords(me, from, to),
                ServiceRecordRow.COLUMNS,
                reader::readServiceRecords,
                destination);
    }

    /** As JSON, and otherwise like the others. */
    void customer(SignedInUser me, UUID customerId, Destination destination) throws IOException {
        try (var turn = turns.take(me.shopId())) {
            Instant now = clock.instant();
            CustomerExportStart start = customers.start(me, customerId);
            var export = new CustomerExportResponse(
                    now,
                    start.shopName(),
                    start.customer(),
                    new Parts<>(start.vehicles(), JOBS_AT_ONCE, ids -> customers.readVehicles(customerId, ids)),
                    new Parts<>(
                            start.serviceRecords(), JOBS_AT_ONCE, ids -> customers.readServiceRecords(customerId, ids)),
                    new Parts<>(start.attachments(), ROWS_AT_ONCE, ids -> customers.readAttachments(customerId, ids)),
                    new Parts<>(start.appointments(), ROWS_AT_ONCE, ids -> customers.readAppointments(me, ids)),
                    new Parts<>(start.messages(), ROWS_AT_ONCE, customers::readMessages));
            json.writeValue(new UntilDeadline(destination.open(), clock, now.plus(settings.longestExport())), export);
        } catch (JacksonIOException e) {
            // The client is gone or too slow. Everything else that fails is unexpected.
            throw e.getCause();
        }
    }

    private void write(
            SignedInUser me,
            @Nullable Language language,
            Supplier<ExportStart> beginning,
            List<DocumentText> columns,
            Function<List<UUID>, ? extends List<? extends ExportRow>> read,
            Destination destination)
            throws IOException {
        try (var turn = turns.take(me.shopId())) {
            Instant deadline = clock.instant().plus(settings.longestExport());
            ExportStart start = beginning.get();
            var csv = new CsvFormat(texts.in(language == null ? start.language() : language), start.zone());
            OutputStream file = destination.open();
            file.write(csv.head(columns));
            for (int from = 0; from < start.ids().size(); from += ROWS_AT_ONCE) {
                List<UUID> ids = start.ids()
                        .subList(from, Math.min(from + ROWS_AT_ONCE, start.ids().size()));
                file.write(csv.lines(inOrder(ids, read.apply(ids))));
                // From here on a failure can only cut the file off, which the client then notices.
                file.flush();
                if (clock.instant().isAfter(deadline)) {
                    throw new EOFException("The client takes too long to read an export");
                }
            }
        }
    }

    /** Without those that have been deleted in the meantime. */
    private static List<? extends ExportRow> inOrder(List<UUID> ids, List<? extends ExportRow> rows) {
        Map<UUID, ExportRow> byId = rows.stream().collect(Collectors.toMap(ExportRow::id, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }
}
