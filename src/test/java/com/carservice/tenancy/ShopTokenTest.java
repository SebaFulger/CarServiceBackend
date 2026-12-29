package com.carservice.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ShopTokenTest {

    private static final UUID SHOP = UUID.fromString("0193f0a1-0000-7000-8000-000000000001");

    @Test
    void readsBackTheShopAndTheHash() {
        ShopToken issued = ShopToken.generate(SHOP);

        assertThat(ShopToken.parse(issued.text())).hasValueSatisfying(parsed -> {
            assertThat(parsed.shopId()).isEqualTo(SHOP);
            assertThat(parsed.hash()).isEqualTo(issued.hash());
        });
    }

    @Test
    void carries256RandomBitsAfterTheShop() {
        String one = ShopToken.generate(SHOP).text();
        String other = ShopToken.generate(SHOP).text();

        // 48 bytes in Base64: 16 for the shop and 32 random ones.
        assertThat(one).hasSize(64).matches("[A-Za-z0-9_-]+");
        assertThat(one.substring(22)).isNotEqualTo(other.substring(22));
    }

    @Test
    void storesAHashThatDoesNotContainTheToken() {
        ShopToken issued = ShopToken.generate(SHOP);

        assertThat(issued.hash()).matches("[0-9a-f]{64}").isNotEqualTo(issued.text());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "abc", "not a token!", "AZPwoQAAcACAAAAAAAAAAQ"})
    void refusesWhatCannotBeOneOfOurs(String text) {
        assertThat(ShopToken.parse(text)).isEmpty();
    }
}
