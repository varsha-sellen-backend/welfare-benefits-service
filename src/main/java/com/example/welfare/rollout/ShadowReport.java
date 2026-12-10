package com.example.welfare.rollout;

import java.util.List;
import java.util.Map;

public record ShadowReport(int rolloutId, int liveVersionAtStart, int candidateVersion, long linesCompared,
                           long differences, Map<DifferenceKind, Long> byKind, List<ShadowSample> samples) {
}
