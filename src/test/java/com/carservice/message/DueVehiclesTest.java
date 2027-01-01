package com.carservice.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.paging.PageResponse;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

class DueVehiclesTest {

    private static final UUID SHOP = UUID.randomUUID();
    private static final SignedInUser ME = new SignedInUser(UUID.randomUUID(), SHOP, UUID.randomUUID(), Role.READ_ONLY);

    private static final UUID OTHER = UUID.fromString("20000000-0000-4000-8000-000000000000");
    private static final UUID POSITIVE = UUID.fromString("10000000-0000-4000-8000-000000000000");

    /** Java takes it for the smallest, because its first bit is set. PostgreSQL has it last. */
    private static final UUID NEGATIVE = UUID.fromString("f0000000-0000-4000-8000-000000000000");

    private final DueRepository due = mock();
    private final ShopRepository shops = mock();
    private final DueVehicles vehicles = new DueVehicles(
            new DueItems(due, mock()),
            due,
            new PastMessages(mock(), Clock.systemUTC()),
            mock(),
            mock(),
            mock(),
            shops,
            Clock.fixed(Instant.parse("2027-01-12T22:30:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void openAShopInBucharest() {
        when(shops.findById(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier", Language.RO)));
    }

    /** From the 13th, which it is in Bucharest already: 60 days back and 30 ahead. */
    @Test
    void putsAllKindsTogetherTheEarliestVehicleFirst() {
        LocalDate from = LocalDate.of(2026, 11, 14);
        LocalDate to = LocalDate.of(2027, 2, 12);
        when(due.findInspections(eq(from), eq(to), isNull(), eq(false), eq(false), any()))
                .thenReturn(List.of(paper(NEGATIVE, "2027-01-20"), paper(POSITIVE, "2027-01-20")));
        when(due.findInsurances(eq(from), eq(to), isNull(), eq(false), eq(false), any()))
                .thenReturn(List.of(paper(NEGATIVE, "2027-01-20")));
        when(due.findRoadTaxes(eq(from), eq(to), isNull(), eq(false), eq(false), any()))
                .thenReturn(List.of(paper(OTHER, "2027-02-12")));
        when(due.findMaintenance(eq(from), eq(to), isNull(), eq(false), eq(false), any()))
                .thenReturn(List.of(paper(OTHER, "2026-11-14")));
        when(due.read(any())).then(call -> rows(call.getArgument(0)));

        PageResponse<DueVehicleResponse> page = vehicles.list(ME, null, PageRequest.of(0, 2));

        assertThat(page.items())
                .extracting(item -> item.vehicle().id(), item -> item.due().size())
                .containsExactly(tuple(OTHER, 2), tuple(POSITIVE, 1));
        assertThat(page.items().getFirst().due())
                .extracting(DueItemResponse::dueOn)
                .containsExactly(LocalDate.of(2026, 11, 14), LocalDate.of(2027, 2, 12));
        assertThat(page.totalItems()).isEqualTo(3);
        assertThat(vehicles.countToCall(ME.shopId())).isEqualTo(3);
        assertThat(vehicles.list(ME, null, PageRequest.of(1, 2)).items())
                .extracting(item -> item.vehicle().id())
                .containsExactly(NEGATIVE);
    }

    private static DueItem paper(UUID vehicle, String day) {
        return new DueItem(vehicle, UUID.randomUUID(), MessageKind.INSPECTION, LocalDate.parse(day));
    }

    /** In no order, as the database has them. */
    private static List<DueVehicleRow> rows(Collection<UUID> ids) {
        return ids.stream()
                .sorted()
                .map(id -> new DueVehicleRow(id, "CJ01ABC", "Dacia", "Logan", null, UUID.randomUUID(), "Ana Pop", null))
                .toList();
    }
}
