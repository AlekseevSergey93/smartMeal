package org.smart.meal.pricing.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PackParserTest {

    @ParameterizedTest(name = "{0} -> {1} {2}")
    @CsvSource(delimiter = '|', textBlock = """
            Melissa Spaghetti No 6 500g                          | 500   | G
            Mitsides Spaghetti 500 g                             | 500   | G
            TRIUMPH ALL PURPOSE 1kg                              | 1000  | G
            Feta PDO 1,5 Kg                                      | 1500  | G
            Kykkos 500ml                                         | 500   | ML
            Lanitis Semi-Skimmed (Yellow) 1L                     | 1000  | ML
            Charalambides Fresh Milk Light, 1,5% Fat, 1L         | 1000  | ML
            Alambra Kefir 1.5% Fat 500ml                         | 500   | ML
            Coca Cola 1.5lt                                      | 1500  | ML
            Olive oil 75cl                                       | 750   | ML
            KEO Beer Tins 330ml X8                               | 2640  | ML
            Carlsberg Beer Tins 8x330ml                          | 2640  | ML
            Twix 50g Twin                                        | 50    | G
            Philippos Free Range Eggs X6 63-73 Large             | 6     | PCS
            Philippos Free Range Eggs 53-63g X15 Medium          | 15    | PCS
            Hope Baby Water Wipes (80pcs)                        | 80    | PCS
            Fay x100 Blue/Red (1-Ply) 33cm Napkins               | 100   | PCS
            MAKNO FARM (M) 6 ΤΕΜΑΧΙΑ                             | 6     | PCS
            Φέτα 400γρ                                           | 400   | G
            Γάλα φρέσκο 2 λίτρα                                  | 2000  | ML
            """)
    void parsesPackSizes(String name, String qty, PackUnit unit) {
        assertThat(PackParser.parse(name)).contains(Pack.of(qty, unit));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Gregoriou Smoked Gammon", "Fresh tomatoes", "Lays Salted", "Pizza 33cm", "Vodka 40%", ""})
    void returnsEmptyWhenThereIsNoPack(String name) {
        assertThat(PackParser.parse(name)).isEmpty();
    }
}
