package com.example.welfare;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.example.welfare.allocation.AllocationBatchRequest;
import com.example.welfare.allocation.AllocationBatchService;
import com.example.welfare.allocation.AllocationLine;
import com.example.welfare.allocation.BenefitCategory;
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
    private final AllocationBatchService batches;

    public TestData(EmployerService employers, EmployerVerificationJob verification, LedgerService ledger,
                    EnrolmentService enrolment, AllocationBatchService batches) {
        this.employers = employers;
        this.verification = verification;
        this.ledger = ledger;
        this.enrolment = enrolment;
        this.batches = batches;
    }

    /** An enrolled employee whose wallet received {@code amountMinor} through a real allocation batch. */
    public UUID employeeWithWallet(long amountMinor) {
        UUID employer = fundedEmployer(amountMinor);
        UUID employee = employeeOf(employer);
        batches.submit(new AllocationBatchRequest("seed-" + UUID.randomUUID(), employer,
                java.util.List.of(new AllocationLine(employee, BenefitCategory.WELLNESS, amountMinor))));
        return employee;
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

    /** Enrols {@code count} employees through the bulk enrolment service and returns their ids in order. */
    public java.util.List<UUID> employeesOf(UUID employerId, int count) {
        java.util.List<UUID> ids = new java.util.ArrayList<>(count);
        for (int start = 0; start < count; start += EnrolmentService.MAX_ROWS) {
            java.util.List<EnrolmentService.EmployeeRow> rows = new java.util.ArrayList<>();
            for (int i = start; i < Math.min(count, start + EnrolmentService.MAX_ROWS); i++) {
                rows.add(new EnrolmentService.EmployeeRow("T-" + i, uniqueFiscalCode(i), "Test", "Employee" + i,
                        "e" + i + "@example.com"));
            }
            enrolment.enrol(employerId, rows).rows().forEach(r -> ids.add(r.employeeId()));
        }
        return ids;
    }

    /** A fiscal code that is unique for each index (format-valid, check character not computed). */
    private static String uniqueFiscalCode(int index) {
        String letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        StringBuilder prefix = new StringBuilder();
        int n = index;
        for (int i = 0; i < 6; i++) {
            prefix.append(letters.charAt(n % 26));
            n /= 26;
        }
        return prefix + "80A01H501Z";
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
