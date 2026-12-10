package com.example.welfare.employee;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EnrolmentController {

    /** Row fields are validated per row by the service, so one bad row never fails the whole request. */
    public record BulkEnrolment(@NotEmpty @Size(max = EnrolmentService.MAX_ROWS) List<EnrolmentService.EmployeeRow> employees) {
    }

    private final EnrolmentService service;

    public EnrolmentController(EnrolmentService service) {
        this.service = service;
    }

    @PostMapping("/employers/{employerId}/employees/bulk")
    public EnrolmentReport enrol(@PathVariable UUID employerId, @Valid @RequestBody BulkEnrolment request) {
        return service.enrol(employerId, request.employees());
    }
}
