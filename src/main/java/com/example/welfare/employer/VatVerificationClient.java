package com.example.welfare.employer;

/** Checks a VAT number with an external registry (VIES in a real system). */
public interface VatVerificationClient {

    boolean isRegistered(VatNumber vatNumber);
}
