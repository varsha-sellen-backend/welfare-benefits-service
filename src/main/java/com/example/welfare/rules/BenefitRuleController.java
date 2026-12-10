package com.example.welfare.rules;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BenefitRuleController {

    private final BenefitRuleService service;

    public BenefitRuleController(BenefitRuleService service) {
        this.service = service;
    }

    @PostMapping("/benefit-rules")
    @ResponseStatus(HttpStatus.CREATED)
    public BenefitRule create(@Valid @RequestBody BenefitRuleService.NewRule rule) {
        return service.create(rule);
    }

    @GetMapping("/benefit-rules/live")
    public BenefitRule live() {
        return service.liveRule();
    }

    @GetMapping("/benefit-rules/{version}")
    public BenefitRule get(@PathVariable int version) {
        return service.rule(version);
    }

    @PostMapping("/benefit-rules/{version}/activate")
    public BenefitRule activate(@PathVariable int version) {
        service.activate(version);
        return service.rule(version);
    }
}
