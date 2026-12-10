package com.example.welfare.spending;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SpendController {

    public record Authorization(@NotNull UUID merchantId, @Positive long amountMinor, @NotBlank String idempotencyKey) {
    }

    public record Amount(@Positive long amountMinor) {
    }

    private final SpendService service;

    public SpendController(SpendService service) {
        this.service = service;
    }

    /** Returns 201 with status AUTHORIZED or DECLINED; a decline is a result, not an error. */
    @PostMapping("/employees/{employeeId}/spends")
    @ResponseStatus(HttpStatus.CREATED)
    public Spend authorize(@PathVariable UUID employeeId, @Valid @RequestBody Authorization request) {
        return service.authorize(employeeId, request.merchantId(), request.amountMinor(), request.idempotencyKey());
    }

    @GetMapping("/spends/{id}")
    public Spend get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/spends/{id}/capture")
    public Spend capture(@PathVariable UUID id, @Valid @RequestBody Amount amount) {
        return service.capture(id, amount.amountMinor());
    }

    @PostMapping("/spends/{id}/void")
    public Spend voidAuthorization(@PathVariable UUID id) {
        return service.voidAuthorization(id);
    }

    @PostMapping("/spends/{id}/refunds")
    public Spend refund(@PathVariable UUID id, @Valid @RequestBody Amount amount) {
        return service.refund(id, amount.amountMinor());
    }
}
