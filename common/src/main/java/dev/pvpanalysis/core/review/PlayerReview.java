package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.text.Msg;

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
    /** English text of {@link #advice}, for the dossier JSON. */
    public List<String> recommendations = new ArrayList<>();
    /** The same tips as translatable messages, for chat and menus; not written to JSON. */
    public transient List<Msg> advice = new ArrayList<>();

    public static final class MetricResult {
        /** Stable key, such as damage_ratio. */
        public String metric;
        /** English label; the translation key is metric.pvp_analysis.&lt;metric&gt;. */
        public String label;
        /** "ratio" (0..1) or "ticks" (lower is better). */
        public String unit;
        public double value;
        public double target;
        /** Distance between value and target in the metric's unit: lead for strengths, shortfall for weaknesses. */
        public double gap;
        /**
         * The three numbers as players see them, formatted before the fields above were rounded: rounding twice would
         * turn 62.47% into 63%.
         */
        public transient Msg valueText;
        public transient Msg targetText;
        public transient Msg gapText;
    }
}
