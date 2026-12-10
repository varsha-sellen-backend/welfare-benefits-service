package com.example.welfare.common;

import java.net.URI;

import com.example.welfare.allocation.BatchConflictException;
import com.example.welfare.allocation.BatchInProgressException;
import com.example.welfare.allocation.BatchProcessingException;
import com.example.welfare.employer.DuplicateVatNumberException;
import com.example.welfare.employer.EmployerNotActiveException;
import com.example.welfare.employer.InvalidVatNumberException;
import com.example.welfare.rollout.RolloutConflictException;
import com.example.welfare.spending.InvalidSpendStateException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps domain exceptions to RFC 7807 problem details (application/problem+json). Each problem has a
 * stable type URI that clients can switch on. Framework errors such as bean validation failures are
 * handled by the superclass, which also answers with problem details.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    public static final String PROBLEM_BASE = "https://welfare-benefits.example/problems/";

    @ExceptionHandler(InvalidVatNumberException.class)
    ProblemDetail invalidVat(InvalidVatNumberException e) {
        return problem(HttpStatus.BAD_REQUEST, "invalid-vat-number", "Invalid VAT number", e.getMessage());
    }

    @ExceptionHandler(DuplicateVatNumberException.class)
    ProblemDetail duplicateVat(DuplicateVatNumberException e) {
        return problem(HttpStatus.CONFLICT, "duplicate-vat-number", "VAT number already registered", e.getMessage());
    }

    @ExceptionHandler(EmployerNotActiveException.class)
    ProblemDetail employerNotActive(EmployerNotActiveException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "employer-not-active", "Employer not active", e.getMessage());
    }

    @ExceptionHandler(BatchConflictException.class)
    ProblemDetail batchConflict(BatchConflictException e) {
        return problem(HttpStatus.CONFLICT, "batch-conflict", "Batch conflict", e.getMessage());
    }

    @ExceptionHandler(BatchInProgressException.class)
    ProblemDetail batchInProgress(BatchInProgressException e) {
        return problem(HttpStatus.CONFLICT, "batch-in-progress", "Batch in progress", e.getMessage());
    }

    @ExceptionHandler(BatchProcessingException.class)
    ProblemDetail batchStopped(BatchProcessingException e) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "batch-interrupted",
                "Batch interrupted; resubmit the same batch to resume", e.getMessage());
    }

    @ExceptionHandler(RolloutConflictException.class)
    ProblemDetail rolloutConflict(RolloutConflictException e) {
        return problem(HttpStatus.CONFLICT, "rollout-conflict", "Rollout conflict", e.getMessage());
    }

    @ExceptionHandler(InvalidSpendStateException.class)
    ProblemDetail invalidSpend(InvalidSpendStateException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-spend-state", "Spend operation not allowed", e.getMessage());
    }

    @ExceptionHandler(ConcurrentUpdateException.class)
    ProblemDetail concurrentUpdate(ConcurrentUpdateException e) {
        return problem(HttpStatus.CONFLICT, "concurrent-update", "Too many concurrent updates; retry", e.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "not-found", "Not found", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "invalid-request", "Invalid request", e.getMessage());
    }

    public static ProblemDetail problem(HttpStatus status, String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(PROBLEM_BASE + type));
        problem.setTitle(title);
        return problem;
    }
}
