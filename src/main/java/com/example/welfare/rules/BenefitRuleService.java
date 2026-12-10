package com.example.welfare.rules;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.common.NotFoundException;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Versioned benefit rules. A version never changes once created, so it is safe to cache, and a batch
 * that records the version it started with gets the same decisions when it resumes.
 */
@Service
public class BenefitRuleService {

    public record NewRule(@Positive long yearlyCapMinor, @NotNull Map<BenefitCategory, @Positive Long> categoryCaps) {
    }

    private final BenefitRuleRepository repository;
    private final Map<Integer, BenefitRule> cache = new ConcurrentHashMap<>();

    public BenefitRuleService(BenefitRuleRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public BenefitRule create(NewRule rule) {
        if (rule.yearlyCapMinor() <= 0) {
            throw new IllegalArgumentException("yearlyCapMinor must be positive");
        }
        rule.categoryCaps().forEach((category, cap) -> {
            if (cap == null || cap <= 0) {
                throw new IllegalArgumentException("Cap for " + category + " must be positive");
            }
        });
        return rule(repository.insert(rule.yearlyCapMinor(), rule.categoryCaps()));
    }

    @Transactional
    public void activate(int version) {
        rule(version);
        repository.setLiveVersion(version);
    }

    @Transactional(readOnly = true)
    public BenefitRule liveRule() {
        return rule(repository.liveVersion());
    }

    public BenefitRule rule(int version) {
        BenefitRule cached = cache.get(version);
        if (cached != null) {
            return cached;
        }
        BenefitRule loaded = repository.find(version)
                .orElseThrow(() -> new NotFoundException("Rule version " + version + " not found"));
        cache.put(version, loaded);
        return loaded;
    }
}
