package com.example.welfare.employer;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EmployerController {

    public record RegisterEmployer(@NotBlank String legalName, @NotBlank String vatNumber) {
    }

    public record Funding(@Positive long amountMinor, @NotBlank String reference) {
    }

    private final EmployerService service;

    public EmployerController(EmployerService service) {
        this.service = service;
    }

    @PostMapping("/employers")
    public ResponseEntity<Employer> register(@Valid @RequestBody RegisterEmployer request) {
        Employer employer = service.register(request.legalName(), request.vatNumber());
        return ResponseEntity.created(URI.create("/employers/" + employer.id())).body(employer);
    }

    @GetMapping("/employers/{id}")
    public Employer get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/employers/{id}/fundings")
    public Map<String, Object> fund(@PathVariable UUID id, @Valid @RequestBody Funding funding) {
        long balance = service.fund(id, funding.amountMinor(), funding.reference());
        return Map.of("employerId", id, "fundingBalanceMinor", balance);
    }
}
