package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Deterministic review of a player against the benchmarks of their next tier (HT1 at the top). The benchmark of a
 * tier is a 0..1 score equal to its Skill threshold / 1000: Skill is a weighted average of 0..1 parts, so a player
 * whose parts all reach that score sits at the threshold. Metrics are read over the Skill Score window; one that no
 * fight measured (no totems, no heals) is left out entirely.
 */
public final class PlayerReviewAnalyzer {
    static final int MAX_STRENGTHS = 2;
    static final int MAX_WEAKNESSES = 3;

    private PlayerReviewAnalyzer() {
    }

    private record Measured(ReviewMetric metric, double value, double score) {
    }

    public static PlayerReview analyze(PlayerProfile profile, PvpConfig c) {
        PlayerReview r = new PlayerReview();
        r.skill = round(profile.skill);
        r.validFights = profile.validFights;
        r.currentTier = PvpTier.of(profile, c);
        PvpTier base = r.currentTier;
        if (base == PvpTier.UNRANKED) {
            base = PvpTier.forSkill(profile.skill, c);
            r.provisionalTier = base;
            r.fightsToRank = c.minFightsForTier - profile.validFights;
        }
        r.nextTier = base.next();
        r.targetTier = r.nextTier == null ? PvpTier.HT1 : r.nextTier;
        if (r.nextTier != null) r.pointsToNextTier = round(Math.max(0, r.nextTier.threshold(c) - profile.skill));
        double targetScore = r.targetTier.threshold(c) / 1000.0;

        List<FightSample> window = SkillCalculator.window(profile.samples, c);
        List<Measured> measured = new ArrayList<>();
        for (ReviewMetric m : ReviewMetric.values()) {
            Double value = m.value(window, c);
            if (value != null) measured.add(new Measured(m, value, m.score(value)));
        }
        // Stable sorts keep enum order on ties, so the review is deterministic
        measured.stream().filter(m -> m.score >= targetScore)
                .sorted(Comparator.comparingDouble((Measured m) -> m.score - targetScore).reversed())
                .limit(MAX_STRENGTHS).forEach(m -> r.strengths.add(result(m, targetScore)));
        measured.stream().filter(m -> m.score < targetScore)
                .sorted(Comparator.comparingDouble((Measured m) -> targetScore - m.score).reversed())
                .limit(MAX_WEAKNESSES).forEach(m -> r.weaknesses.add(result(m, targetScore)));

        if (r.fightsToRank != null) r.advice.add(Texts.ADVICE_RANK_UP.of(r.fightsToRank));
        if (window.isEmpty()) r.advice.add(Texts.ADVICE_NO_FIGHTS.of());
        for (PlayerReview.MetricResult w : r.weaknesses) r.advice.add(advice(w, window, r.targetTier.ordinal() >= PvpTier.LT2.ordinal()));
        if (!window.isEmpty() && r.weaknesses.isEmpty()) {
            r.advice.add(r.nextTier == null ? Texts.ADVICE_ALL_AT_TOP.of() : Texts.ADVICE_ALL_AT_TARGET.of(r.targetTier));
        }
        r.advice.forEach(m -> r.recommendations.add(m.english()));
        return r;
    }

    private static PlayerReview.MetricResult result(Measured m, double targetScore) {
        PlayerReview.MetricResult r = new PlayerReview.MetricResult();
        r.metric = m.metric.key;
        r.label = m.metric.label.english();
        r.unit = m.metric.unit;
        boolean ticks = m.metric.unit.equals("ticks");
        r.value = ticks ? round(m.value) : round3(m.value);
        r.target = ticks ? round(m.metric.valueForScore(targetScore)) : round3(m.metric.valueForScore(targetScore));
        r.gap = ticks ? round(Math.abs(r.value - r.target)) : round3(Math.abs(r.value - r.target));
        return r;
    }

    /** One concrete tip per weakness, quoting the current value and the target. */
    static Msg advice(PlayerReview.MetricResult w, List<FightSample> window, boolean highTier) {
        Msg now = format(w.value, w.unit);
        Msg need = format(w.target, w.unit);
        return switch (w.metric) {
            case "damage_ratio" -> Texts.ADVICE_DAMAGE_RATIO.of(now, need);
            case "attack_charge" -> Texts.ADVICE_ATTACK_CHARGE.of(now, need);
            case "mechanics" -> Texts.ADVICE_MECHANICS.of(now, need, mechanicsTip(window, highTier));
            case "defense" -> Texts.ADVICE_DEFENSE.of(now, need);
            case "retotem" -> Texts.ADVICE_RETOTEM.of(now, need);
            case "heal_efficiency" -> Texts.ADVICE_HEAL.of(now, need);
            case "consistency" -> Texts.ADVICE_CONSISTENCY.of(now, need);
            default -> Texts.ADVICE_GENERIC.of(Texts.metric(w.metric, w.label).of(), now, need);
        };
    }

    /** From this score a style carries a player. */
    private static final double STRONG_STYLE = 0.6;

    /**
     * Crits and combos are two styles and one is enough, so a player is never told to fix the weaker one while the
     * other is strong. Only towards the top tiers is the second style offered as room to grow.
     */
    private static Msg mechanicsTip(List<FightSample> window, boolean highTier) {
        double crits = mean(window, f -> f.critScore != null ? f.critScore : SkillCalculator.critScore(f.critRate));
        double combos = mean(window, f -> f.comboScore != null ? f.comboScore : SkillCalculator.comboLength(f.maxCombo));
        if (Math.max(crits, combos) >= STRONG_STYLE) {
            if (highTier && Math.min(crits, combos) < STRONG_STYLE) {
                return crits > combos ? Texts.ADVICE_MECHANICS_SECOND_COMBO.of() : Texts.ADVICE_MECHANICS_SECOND_CRITS.of();
            }
            return Texts.ADVICE_MECHANICS_TECHNIQUES.of();
        }
        // No style yet: build on the one the player leans to, crits when there is no clear lean
        if (combos > crits + 0.1) {
            return Texts.ADVICE_MECHANICS_COMBO.of(
                    String.format(Locale.ROOT, "%.1f", mean(window, f -> (double) f.maxCombo)));
        }
        return Texts.ADVICE_MECHANICS_CRITS.of(Math.round(mean(window, f -> f.critRate) * 100) + "%");
    }

    private static double mean(List<FightSample> window, Function<FightSample, Double> value) {
        Double mean = FightProcessor.weightedMean(window, value, f -> 1);
        return mean == null ? 0 : mean;
    }

    /** Ratios as a percentage, ticks as "N ticks". */
    public static Msg format(double value, String unit) {
        return unit.equals("ticks") ? Texts.TICKS.of(String.format(Locale.ROOT, "%.1f", value))
                : Msg.literal(Math.round(value * 100) + "%");
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
