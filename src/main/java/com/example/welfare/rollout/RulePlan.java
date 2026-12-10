package com.example.welfare.rollout;

/**
 * Which rule judges an employer's batch, and which candidate (if any) runs beside it in shadow mode.
 * Stored on the batch, so a resumed batch follows the same plan even if the rollout changed meanwhile.
 */
public record RulePlan(int ruleVersion, Integer shadowRolloutId, Integer shadowVersion) {
}
