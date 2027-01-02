package com.carservice.offline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.Sha256;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.support.ApiDescription;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;

class OfflineCopyReaderTest {

    /** Half past midnight in Romania, and still the day before in UTC. */
    private static final Instant NOW = Instant.parse("2026-12-29T22:30:00Z");

    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 11, 30);

    /** The midnights in Romania before the 30th of December and after the 2nd of January. */
    private static final Instant TODAY = Instant.parse("2026-12-29T22:00:00Z");

    private static final Instant FOUR_DAYS_LATER = Instant.parse("2027-01-02T22:00:00Z");
    private static final UUID SHOP = UUID.randomUUID();

    private final OfflineCopyRepository rows = mock();
    private final ShopRepository shops = mock();
    private final OfflineCopyReader reader = readerAt(NOW);

    @BeforeEach
    void openAShop() {
        when(shops.findById(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier Nord", Language.RO)));
    }

    @Test
    void takesNoMoreThanAPhoneShouldKeepAndSaysSo() {
        when(rows.findVehicles(Limit.of(5001))).thenReturn(ids(5001));
        when(rows.findWork(FIRST_DAY, Limit.of(501))).thenReturn(ids(501));
        when(rows.findTemplates(Limit.of(201))).thenReturn(ids(201));
        when(rows.findAppointments(TODAY, FOUR_DAYS_LATER, Limit.of(201))).thenReturn(ids(201));

        OfflineCopyStart start = reader.start(SHOP);

        assertThat(start.complete()).isFalse();
        assertThat(start.vehicles()).hasSize(5000);
        assertThat(start.serviceRecords()).hasSize(500);
        assertThat(start.jobTemplates()).hasSize(200);
        assertThat(start.appointments()).hasSize(200);
    }

    @Test
    void isCompleteAtTheLimit() {
        when(rows.findVehicles(any())).thenReturn(ids(5000));
        when(rows.findWork(eq(FIRST_DAY), any())).thenReturn(ids(500));
        when(rows.findTemplates(any())).thenReturn(ids(200));
        when(rows.findAppointments(any(), any(), any())).thenReturn(ids(200));

        assertThat(reader.start(SHOP).complete()).isTrue();
    }

    /** Each of them alone has to make a difference. */
    @Test
    void hasAnotherStateAsSoonAsOneSumIsDifferent() {
        var states = new ArrayList<String>();
        states.add(reader.stateOf(SHOP));
        for (Runnable change : List.<Runnable>of(
                () -> when(rows.sumUpVehicles()).thenReturn(1L),
                () -> when(rows.sumUpCustomers()).thenReturn(1L),
                () -> when(rows.sumUpWork(FIRST_DAY)).thenReturn(1L),
                () -> when(rows.sumUpTemplates()).thenReturn(1L),
                () -> when(rows.sumUpNames()).thenReturn(1L),
                () -> when(rows.sumUpAppointments(TODAY, FOUR_DAYS_LATER)).thenReturn(1L))) {
            change.run();
            states.add(reader.stateOf(SHOP));
        }

        // With its quotes and what nginx puts in front it has to fit into the 100 letters of the contract.
        assertThat(states).doesNotHaveDuplicates().allMatch(state -> state.length() <= 96);
    }

    /** The copy promises today and the three days after it, also if there is nothing on any of them. */
    @Test
    void hasAnotherStateOnTheNextDay() {
        String today = reader.stateOf(SHOP);

        assertThat(readerAt(Instant.parse("2026-12-30T21:59:00Z")).stateOf(SHOP))
                .isEqualTo(today);
        assertThat(readerAt(Instant.parse("2026-12-30T22:00:00Z")).stateOf(SHOP))
                .isNotEqualTo(today);
    }

    private OfflineCopyReader readerAt(Instant moment) {
        return new OfflineCopyReader(rows, mock(), shops, Clock.fixed(moment, ZoneOffset.UTC));
    }

    /** A phone that has the copy already would never get the new field. */
    @Test
    void countsUpItsShapeWithEveryChangeOfTheAnswer() {
        String answer = ApiDescription.contract().keySet().stream()
                .filter(fact -> fact.startsWith("GET /offline-copy, 200"))
                .collect(Collectors.joining("\n"));

        assertThat(Sha256.hex(answer))
                .as("Count up SHAPE in OfflineCopyReader, and only then write the new value here")
                .isEqualTo("4de5cfb1c5a8edac484d5169991b8abaf1a77275d6c2da5b708c6f463dc6bec5");
    }

    private static List<UUID> ids(int howMany) {
        return Stream.generate(UUID::randomUUID).limit(howMany).toList();
    }
}
