package com.example.welfare.rollout;

import java.util.Optional;
import java.util.UUID;

import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.common.NotFoundException;
import com.example.welfare.rules.BenefitRuleService;
import com.example.welfare.rules.Decision;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gradual rollout of a candidate rule version to a percentage of employers, or a shadow run that only
 * compares the candidate against the live rule. At most one rollout is active at a time.
 */
@Service
public class RolloutService {

    public record NewRollout(int candidateVersion, @Min(0) @Max(100) int percentage, @NotNull RolloutMode mode) {
    }

    private static final int SAMPLE_LIMIT = 50;

    private final RolloutRepository repository;
    private final BenefitRuleService rules;

    public RolloutService(RolloutRepository repository, BenefitRuleService rules) {
        this.repository = repository;
        this.rules = rules;
    }

    @Transactional
    public Rollout start(NewRollout request) {
        validatePercentage(request.percentage());
        rules.rule(request.candidateVersion());
        if (repository.findActive().isPresent()) {
            throw new RolloutConflictException("Another rollout is already active; end it first");
        }
        try {
            int id = repository.insert(request.candidateVersion(), rules.liveRule().version(), request.percentage(),
                    request.mode());
            return get(id);
        } catch (DuplicateKeyException e) {
            throw new RolloutConflictException("Another rollout is already active; end it first");
        }
    }

    @Transactional
    public Rollout changePercentage(int id, int percentage) {
        validatePercentage(percentage);
        requireActive(id);
        repository.updatePercentage(id, percentage);
        return get(id);
    }

    @Transactional
    public Rollout end(int id) {
        get(id);
        repository.end(id);
        return get(id);
    }

    /** Makes the candidate the live rule for everyone and ends the rollout. */
    @Transactional
    public Rollout promote(int id) {
        Rollout rollout = requireActive(id);
        rules.activate(rollout.candidateVersion());
        repository.end(id);
        return get(id);
    }

    @Transactional(readOnly = true)
    public Optional<Rollout> active() {
        return repository.findActive();
    }

    @Transactional(readOnly = true)
    public Rollout get(int id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("Rollout " + id + " not found"));
    }

    /** True if this employer's allocations are judged by the candidate rule right now. */
    @Transactional(readOnly = true)
    public boolean usesCandidate(UUID employerId) {
        return active().filter(r -> r.mode() == RolloutMode.ROLLOUT && r.includes(employerId)).isPresent();
    }

    @Transactional(readOnly = true)
    public RulePlan planFor(UUID employerId) {
        int live = rules.liveRule().version();
        Optional<Rollout> rollout = active().filter(r -> r.includes(employerId));
        if (rollout.isEmpty()) {
            return new RulePlan(live, null, null);
        }
        Rollout r = rollout.get();
        return switch (r.mode()) {
            case ROLLOUT -> new RulePlan(r.candidateVersion(), null, null);
            case SHADOW -> new RulePlan(live, r.id(), r.candidateVersion());
        };
    }

    /** Records one shadow comparison. Runs inside the caller's chunk transaction. */
    public void recordShadow(int rolloutId, String batchId, int lineNo, UUID employerId, UUID employeeId,
                             BenefitCategory category, long amountMinor, Decision live, Decision candidate) {
        DifferenceKind kind = difference(live, candidate);
        repository.insertResult(rolloutId, new ShadowSample(batchId, lineNo, employerId, employeeId, category,
                amountMinor, kind, live.reasonCode(), candidate.reasonCode()));
    }

    @Transactional(readOnly = true)
    public ShadowReport shadowReport(int id) {
        Rollout rollout = get(id);
        var byKind = repository.countDifferences(id);
        long differences = byKind.values().stream().mapToLong(Long::longValue).sum();
        return new ShadowReport(id, repository.liveVersionAtStart(id), rollout.candidateVersion(),
                repository.countCompared(id), differences, byKind, repository.samples(id, SAMPLE_LIMIT));
    }

    static DifferenceKind difference(Decision live, Decision candidate) {
        if (live.allowed() && !candidate.allowed()) {
            return DifferenceKind.LIVE_ALLOWS_CANDIDATE_REJECTS;
        }
        if (!live.allowed() && candidate.allowed()) {
            return DifferenceKind.LIVE_REJECTS_CANDIDATE_ALLOWS;
        }
        if (!live.allowed() && live.reasonCode() != candidate.reasonCode()) {
            return DifferenceKind.DIFFERENT_REASON;
        }
        return null;
    }

    private Rollout requireActive(int id) {
        Rollout rollout = get(id);
        if (!rollout.active()) {
            throw new RolloutConflictException("Rollout " + id + " has ended");
        }
        return rollout;
    }

    private static void validatePercentage(int percentage) {
        if (percentage < 0 || percentage > 100) {
            throw new IllegalArgumentException("percentage must be between 0 and 100");
        }
    }
}
