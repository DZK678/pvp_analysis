package dev.pvpanalysis.core.model;

import java.util.List;
import java.util.Map;

/** Style coefficients (0..1) averaged over recent valid fights, plus the tags derived from them. */
public record CombatStyleProfile(Map<String, Double> coefficients, List<String> tags) {
    public static final CombatStyleProfile EMPTY = new CombatStyleProfile(Map.of(), List.of());
}
