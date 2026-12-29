package com.carservice.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.storage.FileStorage;
import com.carservice.storage.StoredFile;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

class ShopServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);

    private final ShopRepository shops = mock();
    private final Shop shop = new Shop(ME.shopId(), "Atelier Nord", Language.RO);

    @BeforeEach
    void storeShop() {
        ReflectionTestUtils.setField(shop, "version", 3);
        when(shops.findAndLock(ME.shopId())).thenReturn(Optional.of(shop));
    }

    @Test
    void asksWhoeverHasAmountsBeforeTheCurrencyChanges() {
        List<Object> events = new ArrayList<>();
        ShopService service = new ShopService(shops, mock(), mock(), events::add);

        service.update(ME, change(Currency.RON, 3));
        assertThat(events).isEmpty();

        assertThat(service.update(ME, change(Currency.EUR, 3)).currency()).isEqualTo(Currency.EUR);
        assertThat(events).containsExactly(new ShopCurrencyChanging(ME.shopId()));
    }

    @Test
    void keepsEverythingIfTheCurrencyHasToStay() {
        ApplicationEventPublisher refusing = event -> {
            throw new ApiException(ErrorCode.CURRENCY_LOCKED);
        };

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> new ShopService(shops, mock(), mock(), refusing).update(ME, change(Currency.EUR, 3)));

        assertThat(shop.getName()).isEqualTo("Atelier Nord");
        verify(shops, never()).saveAndFlush(any());
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> new ShopService(shops, mock(), mock(), mock()).update(ME, change(Currency.EUR, 2)))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.STALE_VERSION);
    }

    @Test
    void storesThePriceOfAnHourWithTwoDecimals() {
        ShopResponse updated = new ShopService(shops, mock(), mock(), mock()).update(ME, change(Currency.RON, 3));

        assertThat(updated.labourRate()).isEqualTo(new BigDecimal("180.00"));
    }

    @Test
    void keepsTheNewLogoAndDeletesTheOneFromBefore() {
        FileStorage files = mock();
        when(files.addressOf("shop/new")).thenReturn(Optional.of("https://files.example/new"));
        var service = new ShopService(shops, files, mock(), mock());
        var first = new StoredFile(UUID.randomUUID(), "shop/old", Instant.EPOCH);
        var second = new StoredFile(UUID.randomUUID(), "shop/new", Instant.EPOCH);

        service.changeLogo(ME, first);
        verify(files).keep(first);
        verify(files, never()).deleteLater(any());
        assertThat(service.changeLogo(ME, second).logoUrl()).isEqualTo("https://files.example/new");

        verify(files).keep(second);
        verify(files).deleteLater(List.of("shop/old"));
        assertThat(service.changeLogo(ME, null).logoUrl()).isNull();
        verify(files).deleteLater(List.of("shop/new"));
    }

    private static UpdateShopRequest change(Currency currency, int version) {
        return new UpdateShopRequest(
                "Atelier Sud",
                null,
                null,
                null,
                null,
                null,
                null,
                currency,
                Language.EN,
                new BigDecimal("180"),
                null,
                version);
    }
}
