package com.example.welfare.employer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

@IntegrationTest
@TestPropertySource(properties = "welfare.verification.mock.rejected-vat-numbers=IT12345678903")
class EmployerRegistrationTest {

    @Autowired
    TestRestTemplate http;

    @Autowired
    EmployerVerificationJob verification;

    @Autowired
    JdbcClient jdbc;

    @Test
    void registeredEmployerStartsPendingAndBecomesActiveAfterVerification() {
        String vat = TestData.randomItalianVat();
        ResponseEntity<Employer> created = register("Acme Welfare S.p.A.", vat);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getHeaders().getLocation()).hasPath("/employers/" + created.getBody().id());
        assertThat(created.getBody().status()).isEqualTo(EmployerStatus.PENDING);
        assertThat(created.getBody().vatNumber()).isEqualTo(vat);

        verification.verifyPending();

        Employer verified = http.getForObject("/employers/" + created.getBody().id(), Employer.class);
        assertThat(verified.status()).isEqualTo(EmployerStatus.ACTIVE);
    }

    @Test
    void employerFailingVerificationIsRejected() {
        Employer created = register("Blocked S.r.l.", "IT12345678903").getBody();

        verification.verifyPending();

        assertThat(http.getForObject("/employers/" + created.id(), Employer.class).status())
                .isEqualTo(EmployerStatus.REJECTED);
    }

    @Test
    void theSameVatNumberNeverCreatesASecondEmployer() {
        String vat = TestData.randomItalianVat();
        register("First S.r.l.", vat);

        ResponseEntity<ProblemDetail> second = http.postForEntity("/employers",
                Map.of("legalName", "Second S.r.l.", "vatNumber", vat.substring(2)), ProblemDetail.class);

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(second.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(second.getBody().getType().toString()).endsWith("/duplicate-vat-number");
        assertThat(countWithVat(vat)).isEqualTo(1);
    }

    @Test
    void concurrentRegistrationsWithTheSameVatNumberCreateOneEmployer() throws Exception {
        String vat = TestData.randomItalianVat();
        List<Callable<HttpStatus>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> HttpStatus.valueOf(http.postForEntity("/employers",
                    Map.of("legalName", "Race S.r.l.", "vatNumber", vat), String.class).getStatusCode().value()));
        }
        List<HttpStatus> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (Future<HttpStatus> f : pool.invokeAll(calls)) {
                statuses.add(f.get());
            }
        }

        assertThat(statuses).filteredOn(s -> s == HttpStatus.CREATED).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == HttpStatus.CONFLICT).hasSize(9);
        assertThat(countWithVat(vat)).isEqualTo(1);
    }

    @Test
    void invalidVatNumberIsAProblemDetail() {
        ResponseEntity<ProblemDetail> response = http.postForEntity("/employers",
                Map.of("legalName", "Typo S.r.l.", "vatNumber", "IT00743110158"), ProblemDetail.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getType().toString()).endsWith("/invalid-vat-number");
        assertThat(response.getBody().getTitle()).isEqualTo("Invalid VAT number");
    }

    @Test
    void missingLegalNameIsAProblemDetail() {
        ResponseEntity<ProblemDetail> response = http.postForEntity("/employers",
                Map.of("legalName", " ", "vatNumber", TestData.randomItalianVat()), ProblemDetail.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void unknownEmployerIsANotFoundProblem() {
        ResponseEntity<ProblemDetail> response = http.getForEntity("/employers/" + UUID.randomUUID(), ProblemDetail.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void pendingEmployerCannotReceiveFundingOrAllocations() {
        Employer pending = register("Not Yet S.r.l.", TestData.randomItalianVat()).getBody();

        ResponseEntity<ProblemDetail> funding = http.postForEntity("/employers/" + pending.id() + "/fundings",
                Map.of("amountMinor", 100_00, "reference", "f-" + pending.id()), ProblemDetail.class);
        ResponseEntity<ProblemDetail> batch = http.postForEntity("/employers/" + pending.id() + "/allocation-batches",
                Map.of("batchId", "b-" + pending.id(), "lines",
                        List.of(Map.of("employeeId", UUID.randomUUID(), "category", "MEAL", "amountMinor", 1_00))),
                ProblemDetail.class);

        assertThat(funding.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(batch.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(batch.getBody().getType().toString()).endsWith("/employer-not-active");
    }

    @Test
    void activeEmployerIsFundedOverHttp() {
        Employer employer = register("Funded S.r.l.", TestData.randomItalianVat()).getBody();
        verification.verifyPending();

        ResponseEntity<Map> funding = http.postForEntity("/employers/" + employer.id() + "/fundings",
                Map.of("amountMinor", 250_00, "reference", "f-" + employer.id()), Map.class);

        assertThat(funding.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Number) funding.getBody().get("fundingBalanceMinor")).longValue()).isEqualTo(250_00);
    }

    private ResponseEntity<Employer> register(String legalName, String vat) {
        return http.postForEntity("/employers", Map.of("legalName", legalName, "vatNumber", vat), Employer.class);
    }

    private long countWithVat(String vat) {
        return jdbc.sql("select count(*) from employers where vat_number = :vat").param("vat", vat)
                .query(Long.class).single();
    }
}
