package com.carservice.vehicle;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ManufacturersTest {

    @ParameterizedTest
    @CsvSource({
        "UU1KSD0A658123456, Dacia",
        "VF1BZ1G0H51234567, Renault",
        "WVWZZZ1KZAW123456, Volkswagen",
        "TMBJJ7NE8H0123456, Škoda",
        "W0LPD6EC8E1123456, Opel",
        "WF0DXXGAKDCB12345, Ford",
        "WDD2050031R123456, Mercedes-Benz",
        "SAL12345678901234, Land Rover",
        "KMHD381CBHU123456, Hyundai"
    })
    void knowsTheBrandsOnRomanianRoads(String vin, String brand) {
        assertThat(Manufacturers.brandOf(vin)).contains(brand);
    }

    @Test
    void saysNothingAboutACodeItDoesNotHave() {
        assertThat(Manufacturers.brandOf("99999999999999999")).isEmpty();
    }
}
