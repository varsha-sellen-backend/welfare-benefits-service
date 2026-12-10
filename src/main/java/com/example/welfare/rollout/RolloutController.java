package com.example.welfare.rollout;

import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RolloutController {

    public record PercentageChange(@Min(0) @Max(100) int percentage) {
    }

    private final RolloutService service;

    public RolloutController(RolloutService service) {
        this.service = service;
    }

    @PostMapping("/rollouts")
    @ResponseStatus(HttpStatus.CREATED)
    public Rollout start(@Valid @RequestBody RolloutService.NewRollout request) {
        return service.start(request);
    }

    @GetMapping("/rollouts/{id}")
    public Rollout get(@PathVariable int id) {
        return service.get(id);
    }

    @PostMapping("/rollouts/{id}/percentage")
    public Rollout changePercentage(@PathVariable int id, @Valid @RequestBody PercentageChange change) {
        return service.changePercentage(id, change.percentage());
    }

    @PostMapping("/rollouts/{id}/end")
    public Rollout end(@PathVariable int id) {
        return service.end(id);
    }

    @PostMapping("/rollouts/{id}/promote")
    public Rollout promote(@PathVariable int id) {
        return service.promote(id);
    }

    @GetMapping("/rollouts/{id}/shadow-report")
    public ShadowReport shadowReport(@PathVariable int id) {
        return service.shadowReport(id);
    }

    @GetMapping("/rollouts/{id}/employers/{employerId}")
    public Map<String, Object> bucketOf(@PathVariable int id, @PathVariable UUID employerId) {
        Rollout rollout = service.get(id);
        return Map.of("bucket", Bucketing.bucket(rollout.salt(), employerId), "included", rollout.includes(employerId));
    }
}
