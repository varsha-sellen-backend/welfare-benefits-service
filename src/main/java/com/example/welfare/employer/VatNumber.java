package com.example.welfare.employer;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * A VAT number in normalised form: two-letter country prefix followed by the national number, upper case,
 * no spaces or punctuation. Italian numbers (Partita IVA) are also checked with their check digit; other
 * countries are checked for format only. A bare 11-digit number is read as Italian.
 */
public record VatNumber(String value) {

    private static final Map<String, Pattern> FORMATS = Map.of(
            "IT", Pattern.compile("\\d{11}"),
            "DE", Pattern.compile("\\d{9}"),
            "FR", Pattern.compile("[0-9A-Z]{2}\\d{9}"),
            "ES", Pattern.compile("[0-9A-Z]\\d{7}[0-9A-Z]"),
            "NL", Pattern.compile("\\d{9}B\\d{2}"),
            "AT", Pattern.compile("U\\d{8}"),
            "BE", Pattern.compile("[01]\\d{9}"));

    public static VatNumber parse(String raw) {
        if (raw == null) {
            throw new InvalidVatNumberException("VAT number is required");
        }
        String cleaned = raw.toUpperCase().replaceAll("[\\s.\\-]", "");
        if (cleaned.matches("\\d{11}")) {
            cleaned = "IT" + cleaned;
        }
        if (cleaned.length() < 3) {
            throw new InvalidVatNumberException("VAT number '" + raw + "' is too short");
        }
        String country = cleaned.substring(0, 2);
        String national = cleaned.substring(2);
        Pattern format = FORMATS.get(country);
        if (format == null) {
            throw new InvalidVatNumberException("Unsupported VAT country prefix '" + country + "'");
        }
        if (!format.matcher(national).matches()) {
            throw new InvalidVatNumberException("VAT number '" + raw + "' does not match the " + country + " format");
        }
        if (country.equals("IT") && !validItalianCheckDigit(national)) {
            throw new InvalidVatNumberException("VAT number '" + raw + "' has an invalid check digit");
        }
        return new VatNumber(cleaned);
    }

    /** Partita IVA check digit (Luhn variant over the first ten digits). */
    private static boolean validItalianCheckDigit(String digits) {
        int sum = 0;
        for (int i = 0; i < 10; i++) {
            int d = digits.charAt(i) - '0';
            if (i % 2 == 1) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
        }
        return (10 - sum % 10) % 10 == digits.charAt(10) - '0';
    }
}
