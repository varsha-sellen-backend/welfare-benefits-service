package com.example.welfare.employer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class VatNumberTest {

    @ParameterizedTest
    @CsvSource({
            "IT00743110157, IT00743110157",
            "it 007 431 101 57, IT00743110157",
            "00743110157, IT00743110157",
            "IT12345678903, IT12345678903",
            "DE123456789, DE123456789",
            "FRXX123456789, FRXX123456789",
            "ESX1234567X, ESX1234567X",
            "NL123456789B01, NL123456789B01"})
    void acceptsAndNormalisesValidNumbers(String input, String normalised) {
        assertThat(VatNumber.parse(input).value()).isEqualTo(normalised);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "IT00743110158",   // wrong Italian check digit
            "IT0074311015",    // too short
            "IT007431101570",  // too long
            "DE12345678",      // German number too short
            "XX123456789",     // unknown country
            "IT0074311015A",   // letters in an Italian number
            ""})
    void rejectsInvalidNumbers(String input) {
        assertThatThrownBy(() -> VatNumber.parse(input)).isInstanceOf(InvalidVatNumberException.class);
    }
}
