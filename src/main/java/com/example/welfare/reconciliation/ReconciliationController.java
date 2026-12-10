package com.example.welfare.reconciliation;

import com.example.welfare.common.NotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReconciliationController {

    private final ReconciliationJob job;

    public ReconciliationController(ReconciliationJob job) {
        this.job = job;
    }

    /** Runs a reconciliation now, outside the nightly schedule. */
    @PostMapping("/reconciliation/runs")
    public ReconciliationReport run() {
        return job.run();
    }

    @GetMapping("/reconciliation/runs/latest")
    public ReconciliationReport latest() {
        return job.latest().orElseThrow(() -> new NotFoundException("No reconciliation has run yet"));
    }
}
