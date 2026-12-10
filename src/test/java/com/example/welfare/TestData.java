package com.example.welfare;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.example.welfare.employer.EmployerService;
import com.example.welfare.employer.EmployerVerificationJob;
import com.example.welfare.ledger.LedgerService;
import org.springframework.boot.test.context.TestComponent;

/** Creates real data through the real services, so tests never write around the domain rules. */
@TestComponent
public class TestData {

    private final EmployerService employers;
    private final EmployerVerificationJob verification;
    private final LedgerService ledger;

    public TestData(EmployerService employers, EmployerVerificationJob verification, LedgerService ledger) {
        this.employers = employers;
        this.verification = verification;
        this.ledger = ledger;
    }

    /** A registered, verified (ACTIVE) employer. */
    public UUID activeEmployer() {
        UUID id = employers.register("Test Employer S.r.l.", randomItalianVat()).id();
        verification.verify(id);
        return id;
    }

    public UUID fundedEmployer(long amountMinor) {
        UUID id = activeEmployer();
        ledger.fundEmployer(id, amountMinor, "fund-" + id);
        return id;
    }

    /** A random Partita IVA with a valid check digit. */
    public static String randomItalianVat() {
        int[] digits = new int[11];
        for (int i = 0; i < 10; i++) {
            digits[i] = ThreadLocalRandom.current().nextInt(10);
        }
        int sum = 0;
        for (int i = 0; i < 10; i++) {
            int d = digits[i];
            if (i % 2 == 1) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
        }
        digits[10] = (10 - sum % 10) % 10;
        StringBuilder vat = new StringBuilder("IT");
        for (int d : digits) {
            vat.append(d);
        }
        return vat.toString();
    }
}
