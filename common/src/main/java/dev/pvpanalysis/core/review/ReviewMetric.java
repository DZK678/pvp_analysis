package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.text.Text;
import dev.pvpanalysis.core.text.Texts;

import java.util.List;
import java.util.function.Function;

/**
 * A metric the review compares. Each has a 0..1 score, so gaps of different metrics are comparable, and a value in
 * its own unit for display. A metric no fight in the window measured is null and is skipped.
 */
enum ReviewMetric {
    DAMAGE_RATIO("damage_ratio", Texts.METRIC_DAMAGE_RATIO, "ratio", f -> f.damageRatio),
    ATTACK_CHARGE("attack_charge", Texts.METRIC_ATTACK_CHARGE, "ratio", null) {
        @Override
        Double value(List<FightSample> window, PvpConfig c) {
            return FightProcessor.weightedMean(window, f -> f.avgAttackCharge, f -> f.chargedHits);
        }

        @Override
        double score(double value) {
            return SkillCalculator.attackChargeScore(value);
        }

        @Override
        double valueForScore(double score) {
            return 0.5 + 0.4 * score;
        }
    },
    MECHANICS("mechanics", Texts.METRIC_MECHANICS, "ratio", f -> f.mechanics),
    DEFENSE("defense", Texts.METRIC_DEFENSE, "ratio", f -> f.defense),
    RETOTEM("retotem", Texts.METRIC_RETOTEM, "ticks", null) {
        @Override
        Double value(List<FightSample> window, PvpConfig c) {
            return FightProcessor.weightedMean(window, f -> SkillCalculator.judgedRetotemTicks(
                    f.avgRetotemTicks, f.retotems, f.failedRetotems), f -> f.retotems + f.failedRetotems);
        }

        @Override
        double score(double value) {
            return SkillCalculator.retotemScore(value);
        }

        @Override
        double valueForScore(double score) {
            return SkillCalculator.RETOTEM_SLOW_TICKS
                    - (SkillCalculator.RETOTEM_SLOW_TICKS - SkillCalculator.RETOTEM_FAST_TICKS) * score;
        }
    },
    HEAL_EFFICIENCY("heal_efficiency", Texts.METRIC_HEAL_EFFICIENCY, "ratio", f -> f.healEfficiency),
    CONSISTENCY("consistency", Texts.METRIC_CONSISTENCY, "ratio", f -> f.consistency) {
        /** Not judged until it is part of Skill Score. */
        @Override
        Double value(List<FightSample> window, PvpConfig c) {
            return SkillCalculator.hasConsistency(window, c) ? super.value(window, c) : null;
        }
    };

    final String key;
    final Text label;
    final String unit;
    private final Function<FightSample, Double> perFight;

    ReviewMetric(String key, Text label, String unit, Function<FightSample, Double> perFight) {
        this.key = key;
        this.label = label;
        this.unit = unit;
        this.perFight = perFight;
    }

    /** Window average weighted by fight weight; null when no fight measured it. */
    Double value(List<FightSample> window, PvpConfig c) {
        return FightProcessor.weightedMean(window, perFight, f -> 1);
    }

    double score(double value) {
        return Math.max(0, Math.min(1, value));
    }

    /** Inverse of {@link #score}: the value that reaches the given score. */
    double valueForScore(double score) {
        return score;
    }
}
