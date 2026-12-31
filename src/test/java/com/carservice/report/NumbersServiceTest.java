package com.carservice.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.message.DueVehicles;
import com.carservice.report.WorkReportResponse.Month;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NumbersServiceTest {

    private static final UUID SHOP = UUID.randomUUID();

    /** 00:30 on 31 March in Bucharest. */
    private static final Instant NOW = Instant.parse("2027-03-30T21:30:00Z");

    private final WorkNumbers work = mock();
    private final DueVehicles dueVehicles = mock();
    private final ShopRepository shops = mock();
    private final NumbersService numbers =
            new NumbersService(work, dueVehicles, shops, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void openAShopInBucharest() {
        when(shops.findById(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier", Language.RO)));
    }

    @Test
    void endsTheSameDaysOfFebruaryOnItsLastOne() {
        var march = new JobsAndTotal(3, new BigDecimal("0.30"));
        var february = new JobsAndTotal(2, new BigDecimal("80.00"));
        when(work.addUp(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31))).thenReturn(march);
        when(work.addUp(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28))).thenReturn(february);

        TodayResponse today = numbers.today(someone(Role.READ_ONLY));

        assertThat(today.day()).isEqualTo("2027-03-31");
        assertThat(today.thisMonth()).isEqualTo(march);
        assertThat(today.lastMonth()).isEqualTo(february);
        verify(work).countOpen(null);
    }

    @Test
    void addsUpNoAmountsForAMechanic() {
        SignedInUser mechanic = someone(Role.MECHANIC);

        TodayResponse today = numbers.today(mechanic);

        assertThat(today.thisMonth()).isNull();
        assertThat(today.lastMonth()).isNull();
        verify(work, never()).addUp(any(), any());
        verify(work).countOpen(mechanic.userId());
    }

    @Test
    void fillsInTheMonthsWithoutWork() {
        LocalDate from = LocalDate.of(2026, 12, 31);
        LocalDate to = LocalDate.of(2027, 2, 1);
        var february = new Month(YearMonth.of(2027, 2), 1, new BigDecimal("30.00"));
        when(work.addUp(from, to)).thenReturn(new JobsAndTotal(1, new BigDecimal("30.00")));
        when(work.addUpMonths(from, to)).thenReturn(List.of(february));

        assertThat(numbers.report(from, to).months())
                .containsExactly(
                        new Month(YearMonth.of(2026, 12), 0, new BigDecimal("0.00")),
                        new Month(YearMonth.of(2027, 1), 0, new BigDecimal("0.00")),
                        february);
    }

    private static SignedInUser someone(Role role) {
        return new SignedInUser(UUID.randomUUID(), SHOP, UUID.randomUUID(), role);
    }
}
