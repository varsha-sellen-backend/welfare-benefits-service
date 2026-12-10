package com.example.welfare.employee;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.allocation.AllocationBatchRequest;
import com.example.welfare.allocation.AllocationBatchService;
import com.example.welfare.allocation.AllocationLine;
import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.allocation.ReasonCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

@IntegrationTest
class BulkEnrolmentTest {

    @Autowired
    TestRestTemplate http;

    @Autowired
    TestData testData;

    @Autowired
    AllocationBatchService batches;

    @Test
    void eachRowIsReportedAsAcceptedOrRejectedWithAReason() {
        UUID employer = testData.activeEmployer();
        String fiscalCode = TestData.randomFiscalCode();

        EnrolmentReport report = enrol(employer, List.of(
                row("E-1", fiscalCode, "Giulia", "Rossi", "giulia.rossi@example.com"),
                row("E-2", "NOT-A-CODE", "Marco", "Bianchi", "marco@example.com"),
                row("E-3", TestData.randomFiscalCode(), "Anna", "Verdi", "not-an-email"),
                row("E-4", TestData.randomFiscalCode(), "", "Neri", "anna@example.com"),
                row("E-5", fiscalCode, "Giulia", "Rossi", "giulia.rossi@example.com"),
                row("E-6", TestData.randomFiscalCode(), "Luca", "Gallo", "luca.gallo@example.com")))
                .getBody();

        assertThat(report.accepted()).isEqualTo(2);
        assertThat(report.rejected()).isEqualTo(4);
        assertThat(report.rows()).extracting(EnrolmentRowResult::status).containsExactly(
                RowStatus.ACCEPTED, RowStatus.REJECTED, RowStatus.REJECTED, RowStatus.REJECTED,
                RowStatus.REJECTED, RowStatus.ACCEPTED);
        assertThat(report.rows()).extracting(EnrolmentRowResult::reason).containsExactly(
                null, EnrolmentRejection.INVALID_FISCAL_CODE, EnrolmentRejection.INVALID_EMAIL,
                EnrolmentRejection.MISSING_FIELD, EnrolmentRejection.DUPLICATE_IN_REQUEST, null);
        assertThat(report.rows().get(0).employeeId()).isNotNull();
        assertThat(report.rows().get(1).employeeId()).isNull();
        assertThat(report.rows().get(1).row()).isEqualTo(2);
        assertThat(report.rows().get(1).externalRef()).isEqualTo("E-2");
    }

    @Test
    void acceptedRowsAreKeptAndReEnrollingIsRejectedAsAlreadyEnrolled() {
        UUID employer = testData.activeEmployer();
        String fiscalCode = TestData.randomFiscalCode();
        enrol(employer, List.of(row("E-1", fiscalCode, "Giulia", "Rossi", "g@example.com")));

        EnrolmentReport again = enrol(employer, List.of(
                row("E-1", fiscalCode.toLowerCase(), "Giulia", "Rossi", "g@example.com"))).getBody();

        assertThat(again.rows().get(0).reason()).isEqualTo(EnrolmentRejection.ALREADY_ENROLLED);
    }

    @Test
    void theSamePersonCanBeEnrolledByTwoEmployers() {
        String fiscalCode = TestData.randomFiscalCode();
        var first = enrol(testData.activeEmployer(), List.of(row("A", fiscalCode, "Giulia", "Rossi", "g@example.com")));
        var second = enrol(testData.activeEmployer(), List.of(row("B", fiscalCode, "Giulia", "Rossi", "g@example.com")));

        assertThat(first.getBody().accepted()).isEqualTo(1);
        assertThat(second.getBody().accepted()).isEqualTo(1);
    }

    @Test
    void aLargeFileIsEnrolledInOneRequest() {
        UUID employer = testData.activeEmployer();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < 2_000; i++) {
            rows.add(row("E-" + i, TestData.randomFiscalCode(), "Name" + i, "Surname", "e" + i + "@example.com"));
        }

        EnrolmentReport report = enrol(employer, rows).getBody();

        assertThat(report.accepted() + report.rejected()).isEqualTo(2_000);
        assertThat(report.rows()).hasSize(2_000);
    }

    @Test
    void pendingEmployerCannotEnrol() {
        UUID pending = testData.pendingEmployer();
        ResponseEntity<ProblemDetail> response = http.postForEntity("/employers/" + pending + "/employees/bulk",
                Map.of("employees", List.of(row("E-1", TestData.randomFiscalCode(), "A", "B", "a@example.com"))),
                ProblemDetail.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void emptyRequestIsAProblemDetail() {
        ResponseEntity<ProblemDetail> response = http.postForEntity(
                "/employers/" + testData.activeEmployer() + "/employees/bulk",
                Map.of("employees", List.of()), ProblemDetail.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void allocationToSomeoneNotEnrolledByThatEmployerIsRejected() {
        UUID employer = testData.fundedEmployer(1_000_00);
        UUID otherEmployersEmployee = testData.employeeOf(testData.activeEmployer());

        var summary = batches.submit(new AllocationBatchRequest("batch-" + UUID.randomUUID(), employer, List.of(
                new AllocationLine(otherEmployersEmployee, BenefitCategory.MEAL, 10_00),
                new AllocationLine(UUID.randomUUID(), BenefitCategory.MEAL, 10_00),
                new AllocationLine(testData.employeeOf(employer), BenefitCategory.MEAL, 10_00))));

        assertThat(summary.lines()).extracting(l -> l.reasonCode()).containsExactly(
                ReasonCode.EMPLOYEE_NOT_ENROLLED, ReasonCode.EMPLOYEE_NOT_ENROLLED, null);
    }

    private ResponseEntity<EnrolmentReport> enrol(UUID employer, List<Map<String, Object>> rows) {
        return http.postForEntity("/employers/" + employer + "/employees/bulk", Map.of("employees", rows),
                EnrolmentReport.class);
    }

    private static Map<String, Object> row(String ref, String fiscalCode, String first, String last, String email) {
        Map<String, Object> row = new HashMap<>();
        row.put("externalRef", ref);
        row.put("fiscalCode", fiscalCode);
        row.put("firstName", first);
        row.put("lastName", last);
        row.put("email", email);
        return row;
    }
}
