package com.example.welfare.allocation;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AllocationBatchController {

    public record SubmitBatch(@NotBlank String batchId, @NotEmpty List<@Valid AllocationLine> lines) {
    }

    private final AllocationBatchService service;

    public AllocationBatchController(AllocationBatchService service) {
        this.service = service;
    }

    @PostMapping("/employers/{employerId}/allocation-batches")
    public BatchSummary submit(@PathVariable UUID employerId, @Valid @RequestBody SubmitBatch body) {
        return service.submit(new AllocationBatchRequest(body.batchId(), employerId, body.lines()));
    }

    @GetMapping("/allocation-batches/{batchId}")
    public BatchSummary get(@PathVariable String batchId) {
        return service.summary(batchId);
    }
}
