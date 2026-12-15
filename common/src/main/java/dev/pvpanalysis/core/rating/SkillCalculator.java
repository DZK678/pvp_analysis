package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.technique.Technique;

import java.util.List;
import java.util.Map;

/** Skill Score 0..1000: weighted moving average over the latest valid fights. */
public final class SkillCalculator {
    private SkillCalculator() {
    }

    /** dealt / (dealt + taken): 0.5 means an even trade. */
    public static double damageRatio(double dealt, double taken) {
        double total = dealt + taken;
        return total <= 0 ? 0.5 : dealt / total;
    }

    public static double mechanics(ParticipantState p) {
        double critRate = critRate(p);
        double combo = clamp((p.maxCombo - 1) / 5.0);
        double shields = clamp(p.shieldsDisabled / 2.0);
        double techniques = 0;
        for (Map.Entry<Technique, Integer> e : p.techniques.entrySet()) techniques += e.getKey().weight * e.getValue();
        techniques = clamp(techniques / 4.0);

        double score = critRate * 0.30 + combo * 0.25 + techniques * 0.30 + shields * 0.15;
        int shots = Math.max(p.rangedShots, p.rangedHits);
        // Accuracy counts only for those who shoot, in proportion to how much of their damage is ranged
        if (shots > 0 && p.dealt > 0) {
            double rangedPart = clamp(p.rangedDamage / p.dealt);
            score = score * (1 - rangedPart) + (0.6 * rangedAccuracy(p) + 0.4 * score) * rangedPart;
        }
        return clamp(score);
    }

    public static double critRate(ParticipantState p) {
        return p.meleeHits == 0 ? 0 : clamp((double) p.crits / p.meleeHits);
    }

    public static double rangedAccuracy(ParticipantState p) {
        // The opening shot precedes the session, so hits may exceed counted shots
        int shots = Math.max(p.rangedShots, p.rangedHits);
        return shots == 0 ? 0 : (double) p.rangedHits / shots;
    }

    /** 1 = free damage; 0.5 when the cost per 100 damage equals efficiencyCostReference; 0 without damage. */
    public static double resourceEfficiency(double consumedValue, double dealt, PvpConfig c) {
        if (dealt <= 0) return 0;
        double costPer100 = consumedValue * 100.0 / dealt;
        return 1.0 / (1.0 + costPer100 / c.efficiencyCostReference);
    }

    /** Win part (60%) plus survival part (40%); averaging over fights yields win rate and survivability. */
    public static double consistency(Outcome outcome, boolean survived) {
        double win = switch (outcome) {
            case WIN -> 1.0;
            case DRAW -> 0.5;
            case LOSS -> 0.0;
        };
        return win * 0.6 + (survived ? 0.4 : 0.0);
    }

    /** Score of a single fight, 0..1000. */
    public static double fightScore(FightSample s, PvpConfig c) {
        PvpConfig.SkillWeights w = c.skillWeights;
        double sum = w.damageRatio + w.mechanics + w.resourceEfficiency + w.consistency;
        return 1000 * (s.damageRatio * w.damageRatio + s.mechanics * w.mechanics
                + s.efficiency * w.resourceEfficiency + s.consistency * w.consistency) / sum;
    }

    /** Weighted average over the window; 0 without fights. */
    public static double skill(List<FightSample> samples, PvpConfig c) {
        double sum = 0;
        double weights = 0;
        for (FightSample s : window(samples, c)) {
            sum += fightScore(s, c) * s.weight;
            weights += s.weight;
        }
        return weights == 0 ? 0 : sum / weights;
    }

    /**
     * The newest samples worth {@code skillWindow} full fights. Counting weight rather than samples stops
     * low-weight repeat fights from flushing real ones out of the window.
     */
    public static List<FightSample> window(List<FightSample> samples, PvpConfig c) {
        double weight = 0;
        int from = samples.size();
        while (from > 0 && weight < c.skillWindow - 1e-9) weight += samples.get(--from).weight;
        return samples.subList(from, samples.size());
    }

    static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
