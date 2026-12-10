package com.example.welfare.employer;

import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Stand-in for a real registry lookup. Every well-formed number is treated as registered, except the
 * numbers configured in {@code welfare.verification.mock.rejected-vat-numbers}.
 */
@Component
class MockVatVerificationClient implements VatVerificationClient {

    private final Set<String> rejected;

    MockVatVerificationClient(@Value("${welfare.verification.mock.rejected-vat-numbers:}") Set<String> rejected) {
        this.rejected = Set.copyOf(rejected);
    }

    @Override
    public boolean isRegistered(VatNumber vatNumber) {
        return !rejected.contains(vatNumber.value());
    }
}
