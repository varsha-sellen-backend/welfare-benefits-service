package com.example.welfare;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.example.welfare.employee.EnrolmentService;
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
    private final EnrolmentService enrolment;

    public TestData(EmployerService employers, EmployerVerificationJob verification, LedgerService ledger,
                    EnrolmentService enrolment) {
        this.employers = employers;
        this.verification = verification;
        this.ledger = ledger;
        this.enrolment = enrolment;
    }

    /** A registered employer that has not been verified yet. */
    public UUID pendingEmployer() {
        return employers.register("Pending Employer S.r.l.", randomItalianVat()).id();
    }

    /** Enrols a new employee with the employer and returns the employee id. */
    public UUID employeeOf(UUID employerId) {
        return enrolment.enrolOne(employerId, new EnrolmentService.EmployeeRow(
                "T-" + UUID.randomUUID(), randomFiscalCode(), "Test", "Employee", "test@example.com"));
    }

    /** A random string in the Italian fiscal code format (the check character is not computed). */
    public static String randomFiscalCode() {
        var random = ThreadLocalRandom.current();
        String letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        String months = "ABCDEHLMPRST";
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            code.append(letters.charAt(random.nextInt(26)));
        }
        code.append(String.format("%02d", random.nextInt(100)));
        code.append(months.charAt(random.nextInt(months.length())));
        code.append(String.format("%02d", 1 + random.nextInt(71)));
        code.append(letters.charAt(random.nextInt(26)));
        code.append(String.format("%03d", random.nextInt(1000)));
        code.append(letters.charAt(random.nextInt(26)));
        return code.toString();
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
