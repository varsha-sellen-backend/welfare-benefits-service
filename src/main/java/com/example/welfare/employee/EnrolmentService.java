package com.example.welfare.employee;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.example.welfare.employer.EmployerService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bulk enrolment with partial success: every row is validated on its own, valid rows are enrolled and
 * invalid rows are reported with a reason, in the same response.
 */
@Service
public class EnrolmentService {

    public record EmployeeRow(String externalRef, String fiscalCode, String firstName, String lastName, String email) {
    }

    public static final int MAX_ROWS = 10_000;

    /**
     * Italian fiscal code layout, allowing the letter substitutions used for homocodes in the digit
     * positions. Format only: the final check character is not verified.
     */
    private static final Pattern FISCAL_CODE = Pattern.compile(
            "[A-Z]{6}[0-9LMNPQRSTUV]{2}[ABCDEHLMPRST][0-9LMNPQRSTUV]{2}[A-Z][0-9LMNPQRSTUV]{3}[A-Z]");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private final EmployeeRepository repository;
    private final EmployerService employers;

    public EnrolmentService(EmployeeRepository repository, EmployerService employers) {
        this.repository = repository;
        this.employers = employers;
    }

    @Transactional
    public EnrolmentReport enrol(UUID employerId, List<EmployeeRow> rows) {
        if (rows == null || rows.isEmpty()) {
            throw new IllegalArgumentException("At least one employee row is required");
        }
        if (rows.size() > MAX_ROWS) {
            throw new IllegalArgumentException("At most " + MAX_ROWS + " rows per request");
        }
        employers.requireActive(employerId);

        List<EnrolmentRowResult> results = new ArrayList<>(rows.size());
        Set<String> seen = new HashSet<>();
        int rowNo = 0;
        for (EmployeeRow row : rows) {
            rowNo++;
            String ref = row == null ? null : row.externalRef();
            Optional<EnrolmentRejection> invalid = validate(row);
            if (invalid.isPresent()) {
                results.add(EnrolmentRowResult.rejected(rowNo, ref, invalid.get()));
                continue;
            }
            String fiscalCode = normalise(row.fiscalCode());
            if (!seen.add(fiscalCode)) {
                results.add(EnrolmentRowResult.rejected(rowNo, ref, EnrolmentRejection.DUPLICATE_IN_REQUEST));
                continue;
            }
            int current = rowNo;
            results.add(repository.insert(employerId, row, fiscalCode)
                    .map(id -> EnrolmentRowResult.accepted(current, ref, id))
                    .orElseGet(() -> EnrolmentRowResult.rejected(current, ref, EnrolmentRejection.ALREADY_ENROLLED)));
        }
        int accepted = (int) results.stream().filter(r -> r.status() == RowStatus.ACCEPTED).count();
        return new EnrolmentReport(employerId, accepted, results.size() - accepted, results);
    }

    /** Enrols a single employee and returns their id; throws if the row is rejected. */
    @Transactional
    public UUID enrolOne(UUID employerId, EmployeeRow row) {
        EnrolmentRowResult result = enrol(employerId, List.of(row)).rows().get(0);
        if (result.status() != RowStatus.ACCEPTED) {
            throw new IllegalArgumentException("Enrolment rejected: " + result.reason());
        }
        return result.employeeId();
    }

    @Transactional(readOnly = true)
    public boolean exists(UUID employeeId) {
        return repository.exists(employeeId);
    }

    @Transactional(readOnly = true)
    public boolean isEnrolled(UUID employerId, UUID employeeId) {
        return repository.isEnrolled(employerId, employeeId);
    }

    private static Optional<EnrolmentRejection> validate(EmployeeRow row) {
        if (row == null || blank(row.fiscalCode()) || blank(row.firstName()) || blank(row.lastName())
                || blank(row.email())) {
            return Optional.of(EnrolmentRejection.MISSING_FIELD);
        }
        if (!FISCAL_CODE.matcher(normalise(row.fiscalCode())).matches()) {
            return Optional.of(EnrolmentRejection.INVALID_FISCAL_CODE);
        }
        if (!EMAIL.matcher(row.email().strip()).matches()) {
            return Optional.of(EnrolmentRejection.INVALID_EMAIL);
        }
        return Optional.empty();
    }

    private static String normalise(String fiscalCode) {
        return fiscalCode.strip().toUpperCase();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
