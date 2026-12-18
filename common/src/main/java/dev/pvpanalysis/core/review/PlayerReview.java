package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.rating.PvpTier;

import java.util.ArrayList;
import java.util.List;

/** Result of {@link PlayerReviewAnalyzer}. Field names become snake_case JSON keys in the dossier. */
public final class PlayerReview {
    public PvpTier currentTier;
    /** The tier above; null at HT1. For UNRANKED, the tier above the provisional one. */
    public PvpTier nextTier;
    /** Tier whose benchmarks were compared: the next tier, or HT1 at the top. */
    public PvpTier targetTier;
    /** Skill Score still missing for the next tier; null at HT1. */
    public Double pointsToNextTier;
    public double skill;
    public int validFights;
    /** Only for UNRANKED: the tier the Skill Score would give, and valid fights still needed. */
    public PvpTier provisionalTier;
    public Integer fightsToRank;
    /** Best metrics at or above the target tier, best first. */
    public List<MetricResult> strengths = new ArrayList<>();
    /** Metrics below the target tier, largest gap first. */
    public List<MetricResult> weaknesses = new ArrayList<>();
    public List<String> recommendations = new ArrayList<>();

    public static final class MetricResult {
        /** Stable key, such as damage_ratio. */
        public String metric;
        public String label;
        /** "ratio" (0..1) or "ticks" (lower is better). */
        public String unit;
        public double value;
        public double target;
        /** Distance between value and target in the metric's unit: lead for strengths, shortfall for weaknesses. */
        public double gap;
    }
}
