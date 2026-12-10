package com.example.welfare.allocation;

import java.time.Clock;
import java.time.Year;
import java.util.Map;

import com.example.welfare.employee.EnrolmentService;
import com.example.welfare.ledger.LedgerService;
import com.example.welfare.ledger.PostResult;
import com.example.welfare.observability.WelfareMetrics;
import com.example.welfare.outbox.OutboxWriter;
import com.example.welfare.rollout.RolloutService;
import com.example.welfare.rules.BenefitRule;
import com.example.welfare.rules.BenefitRuleService;
import com.example.welfare.rules.Decision;
import com.example.welfare.rules.Usage;
import org.springframework.stereotype.Component;

/** Applies one allocation line inside the caller's transaction and records its outcome. */
@Component
class AllocationLineHandler {

    private final LedgerService ledger;
    private final AllocationBatchRepository repository;
    private final BenefitUsageRepository usage;
    private final BenefitRuleService rules;
    private final RolloutService rollouts;
    private final EnrolmentService enrolment;
    private final OutboxWriter outbox;
    private final WelfareMetrics metrics;
    private final Clock clock;

    AllocationLineHandler(LedgerService ledger, AllocationBatchRepository repository, BenefitUsageRepository usage,
                          BenefitRuleService rules, RolloutService rollouts, EnrolmentService enrolment,
                          OutboxWriter outbox, WelfareMetrics metrics, Clock clock) {
        this.ledger = ledger;
        this.repository = repository;
        this.usage = usage;
        this.rules = rules;
        this.rollouts = rollouts;
        this.enrolment = enrolment;
        this.outbox = outbox;
        this.metrics = metrics;
        this.clock = clock;
    }

    /** Ledger reference for a line. Unique per line, so re-applying a line is a no-op in the ledger. */
    static String reference(String batchId, int lineNo) {
        return "alloc:" + batchId + ":" + lineNo;
    }

    void apply(AllocationBatchRepository.PendingLine line) {
        if (!enrolment.isEnrolled(line.employerId(), line.employeeId())) {
            reject(line, ReasonCode.EMPLOYEE_NOT_ENROLLED);
            return;
        }
        int year = Year.now(clock).getValue();
        BenefitRule rule = rules.rule(line.ruleVersion());
        Usage current = usage.lockAndRead(line.employeeId(), year, line.category());
        Decision decision = rule.evaluate(current, line.category(), line.amountMinor());
        if (line.shadowVersion() != null) {
            // Shadow: evaluate the candidate on the same inputs and record the comparison; never apply it.
            Decision candidate = rules.rule(line.shadowVersion()).evaluate(current, line.category(), line.amountMinor());
            rollouts.recordShadow(line.shadowRolloutId(), line.batchId(), line.lineNo(), line.employerId(),
                    line.employeeId(), line.category(), line.amountMinor(), decision, candidate);
        }
        if (!decision.allowed()) {
            reject(line, decision.reasonCode());
            return;
        }

        PostResult result = ledger.tryAllocate(line.employerId(), line.employeeId(), line.amountMinor(),
                reference(line.batchId(), line.lineNo()));
        switch (result.status()) {
            case APPLIED -> {
                usage.add(line.employeeId(), year, line.category(), line.amountMinor());
                repository.markLine(line.batchId(), line.lineNo(), LineStatus.APPLIED, null);
                outbox.append(OutboxWriter.BENEFIT_ALLOCATED, line.employeeId().toString(), Map.of(
                        "batchId", line.batchId(),
                        "lineNo", line.lineNo(),
                        "employerId", line.employerId(),
                        "employeeId", line.employeeId(),
                        "category", line.category().name(),
                        "amountMinor", line.amountMinor(),
                        "currency", "EUR",
                        "ruleVersion", line.ruleVersion()));
                metrics.lineApplied();
            }
            case ALREADY_APPLIED -> {
                repository.markLine(line.batchId(), line.lineNo(), LineStatus.APPLIED, null);
                metrics.lineApplied();
            }
            case INSUFFICIENT_FUNDS -> reject(line, ReasonCode.INSUFFICIENT_FUNDS);
        }
    }

    private void reject(AllocationBatchRepository.PendingLine line, ReasonCode reason) {
        repository.markLine(line.batchId(), line.lineNo(), LineStatus.REJECTED, reason);
        metrics.lineRejected(reason.name());
    }
}
