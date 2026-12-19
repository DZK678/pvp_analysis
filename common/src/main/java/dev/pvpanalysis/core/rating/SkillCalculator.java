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

    // Mechanics parts. The first four always count; the optional ones join the average only when the fight
    // measured them, so a fight without that data scores exactly as before they existed.
    static final double CRIT = 0.30;
    static final double COMBO = 0.25;
    static final double TECHNIQUES = 0.30;
    static final double SHIELD_BREAKS = 0.15;
    static final double ATTACK_CHARGE = 0.15;
    static final double DEFENSE = 0.10;
    static final double RETOTEM = 0.10;
    /** Re-totem at or below this many ticks is perfect; at or above the slow mark it scores 0. */
    public static final double RETOTEM_FAST_TICKS = 4;
    public static final double RETOTEM_SLOW_TICKS = 40;
    /** Share of Resource Efficiency that wasted or enemy heals can take away. */
    static final double HEAL_WASTE_PENALTY = 0.3;

    public static double mechanics(ParticipantState p) {
        double combo = comboLength(p);
        double critsOrCombos = Math.max(critRate(p), comboControl(p));
        double shields = clamp(p.shieldsDisabled / 2.0);
        double techniques = 0;
        for (Map.Entry<Technique, Integer> e : p.techniques.entrySet()) techniques += e.getKey().weight * e.getValue();
        techniques = clamp(techniques / 4.0);

        double score = critsOrCombos * CRIT + combo * COMBO + techniques * TECHNIQUES + shields * SHIELD_BREAKS;
        double weight = CRIT + COMBO + TECHNIQUES + SHIELD_BREAKS;
        Double charge = avgAttackCharge(p);
        if (charge != null) {
            score += attackChargeScore(charge) * ATTACK_CHARGE;
            weight += ATTACK_CHARGE;
        }
        Double defense = defense(p);
        if (defense != null) {
            score += defense * DEFENSE;
            weight += DEFENSE;
        }
        Double retotem = avgRetotemTicks(p);
        if (retotem != null) {
            score += retotemScore(retotem) * RETOTEM;
            weight += RETOTEM;
        }
        score /= weight;

        int shots = Math.max(p.rangedShots, p.rangedHits);
        // Accuracy counts only for those who shoot, in proportion to how much of their damage is ranged
        if (shots > 0 && p.dealt > 0) {
            double rangedPart = clamp(p.rangedDamage / p.dealt);
            score = score * (1 - rangedPart) + (0.6 * rangedAccuracy(p) + 0.4 * score) * rangedPart;
        }
        return clamp(score);
    }

    /** Mean attack charge (0..1) of melee hits; null when no swing was measured. */
    public static Double avgAttackCharge(ParticipantState p) {
        return p.chargedHits == 0 ? null : p.chargeSum / p.chargedHits;
    }

    /** 0 at half charge or less (spam clicking), 1 at 90% and above. */
    public static double attackChargeScore(double avgCharge) {
        return clamp((avgCharge - 0.5) / 0.4);
    }

    /** Share of shield blocks that were parries; null without blocks. */
    public static Double shieldParryRate(ParticipantState p) {
        return p.shieldBlocks == 0 ? null : clamp((double) p.shieldParries / p.shieldBlocks);
    }

    /** Share of melee hits taken that were jump-reset; null when not hit in melee. */
    public static Double jumpResetRate(ParticipantState p) {
        return p.meleeHitsTaken == 0 ? null : clamp((double) p.count(Technique.JUMP_RESET) / p.meleeHitsTaken);
    }

    /**
     * Defensive play: parry rate and jump-resets (half of all hits taken is already perfect), plus a bonus per
     * blocked mace smash. Null when there was nothing to defend against.
     */
    public static Double defense(ParticipantState p) {
        int maceBlocks = p.count(Technique.MACE_BLOCK);
        if (p.shieldBlocks == 0 && maceBlocks == 0 && p.meleeHitsTaken < 3) return null;
        double sum = 0;
        int parts = 0;
        Double parry = shieldParryRate(p);
        if (parry != null) {
            sum += parry;
            parts++;
        }
        Double jump = jumpResetRate(p);
        if (jump != null) {
            sum += clamp(jump * 2);
            parts++;
        }
        return clamp((parts == 0 ? 0 : sum / parts) + 0.25 * maceBlocks);
    }

    /** Mean ticks from a totem pop to the next totem in the offhand; null without re-totems. */
    public static Double avgRetotemTicks(ParticipantState p) {
        return p.retotems == 0 ? null : (double) p.retotemTicks / p.retotems;
    }

    public static double retotemScore(double avgTicks) {
        return clamp((RETOTEM_SLOW_TICKS - avgTicks) / (RETOTEM_SLOW_TICKS - RETOTEM_FAST_TICKS));
    }

    /**
     * Useful heals / all heals, where healing an opponent with a splash potion counts as a heal too; null without
     * any heal.
     */
    public static Double healEfficiency(ParticipantState p) {
        int total = p.heals + p.enemyHeals;
        return total == 0 ? null : clamp((double) (p.heals - p.wastedHeals) / total);
    }

    public static double critRate(ParticipantState p) {
        return p.meleeHits == 0 ? 0 : clamp((double) p.crits / p.meleeHits);
    }

    /** Longest streak: nothing for a single hit, full from 6 hits. */
    static double comboLength(ParticipantState p) {
        return clamp((p.maxCombo - 1) / 5.0);
    }

    /**
     * How much a player fights through combos: the share of melee hits that belong to one, limited by the longest
     * streak. Takes the place of the crit rate when higher, because a sprint hit can never be a crit. One lucky
     * streak in a long fight is a small share, and one short streak in a short fight is limited by its length.
     */
    public static double comboControl(ParticipantState p) {
        return p.meleeHits == 0 ? 0 : Math.min(comboLength(p), clamp((double) p.comboHits / p.meleeHits));
    }

    public static double rangedAccuracy(ParticipantState p) {
        // The opening shot precedes the session, so hits may exceed counted shots
        int shots = Math.max(p.rangedShots, p.rangedHits);
        return shots == 0 ? 0 : (double) p.rangedHits / shots;
    }

    /** 1 = free damage; 0.5 when the cost per 100 damage equals efficiencyCostReference; 0 without damage. */
    public static double resourceEfficiency(double consumedValue, double dealt, PvpConfig c) {
        return resourceEfficiency(consumedValue, dealt, null, c);
    }

    /** As above; poor heal efficiency (wasted or enemy heals) removes up to 30% of it. */
    public static double resourceEfficiency(double consumedValue, double dealt, Double healEfficiency, PvpConfig c) {
        if (dealt <= 0) return 0;
        double costPer100 = consumedValue * 100.0 / dealt;
        double base = 1.0 / (1.0 + costPer100 / c.efficiencyCostReference);
        return healEfficiency == null ? base : base * (1 - HEAL_WASTE_PENALTY * (1 - clamp(healEfficiency)));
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
