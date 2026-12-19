package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.DebuffThrow;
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

    // Mechanics parts. Only style always counts; the others join the average when the fight gave a reason to judge
    // them, and otherwise leave their weight to the rest.
    static final double STYLE = 0.50;
    static final double TECHNIQUES = 0.30;
    /** Part of the Techniques share that goes to thrown debuffs, when there were any. */
    static final double DEBUFFS = 0.10;
    static final double SHIELD_PLAY = 0.20;
    /** Share of the stronger of the two styles (crits, combos); the rest rewards mastering both. */
    static final double DOMINANT_STYLE = 0.75;
    /** Share of melee hits that are crits, or belong to combos, from which a style is perfect. */
    static final double FULL_STYLE_RATE = 0.6;
    /** The most that crits on a broken shield add to the crit score, and sprint hits to the combo score. */
    static final double STYLE_BONUS = 0.2;
    static final double ATTACK_CHARGE = 0.15;
    static final double DEFENSE = 0.10;
    static final double RETOTEM = 0.10;
    /** Re-totem at or below this many ticks is perfect; at or above the slow mark it scores 0. */
    public static final double RETOTEM_FAST_TICKS = 4;
    public static final double RETOTEM_SLOW_TICKS = 40;
    /** A block that is not a parry: the hit was still stopped. A parry is worth 1. */
    static final double PLAIN_BLOCK = 0.6;
    /** Share of melee hits taken that are jump-reset, from which jump-resets are perfect. */
    static final double FULL_JUMP_RESET_RATE = 0.4;
    /** Heal efficiency that neither raises nor lowers Resource Efficiency. */
    static final double NEUTRAL_HEALS = 0.7;
    /** Share of Resource Efficiency lost when every heal is wasted or heals an enemy. */
    static final double HEAL_WASTE_PENALTY = 0.5;
    /** Shares of the gap to a perfect score closed by perfectly clean heals, and by damage that cost nothing. */
    static final double CLEAN_HEAL_BONUS = 0.25;
    static final double THRIFT_BONUS = 0.25;
    /** Value the opponents must have spent for the comparison to count in full: four golden apples. */
    static final double COMPARABLE_SPENDING = 60;

    public static double mechanics(ParticipantState p) {
        double score = styleScore(critScore(p), comboScore(p)) * STYLE;
        double weight = STYLE;
        Double shield = shieldPlay(p);
        if (shield != null) {
            score += shield * SHIELD_PLAY;
            weight += SHIELD_PLAY;
        }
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
        Double retotem = judgedRetotemTicks(p);
        if (retotem != null) {
            score += retotemScore(retotem) * RETOTEM;
            weight += RETOTEM;
        }
        double techniquesWeight = TECHNIQUES;
        Double debuffs = debuffQuality(p);
        if (debuffs != null) {
            score += debuffs * DEBUFFS;
            weight += DEBUFFS;
            techniquesWeight -= DEBUFFS;
        }
        // A mace or a spear in real use is judged by its techniques. Otherwise techniques are a bonus: they never cost
        // a sword or axe fighter anything
        double techniques = techniqueScore(p);
        if (usedSpecialWeapon(p) || techniques > score / weight) {
            score += techniques * techniquesWeight;
            weight += techniquesWeight;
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

    static double techniqueScore(ParticipantState p) {
        double sum = 0;
        for (Map.Entry<Technique, Integer> e : p.techniques.entrySet()) sum += e.getKey().weight * e.getValue();
        return clamp(sum / 4.0);
    }

    /** Mace and spear hits from which a fight is judged by techniques; a single one may be a misclick. */
    static final int MIN_SPECIAL_HITS = 2;

    /** Actual hits, not the hotbar: on an SMP a mace or a spear is often carried as a spare or to travel. */
    static boolean usedSpecialWeapon(ParticipantState p) {
        return p.maceHits + p.spearHits >= MIN_SPECIAL_HITS;
    }

    /** Mean score of the harmful potions thrown; null when none was. */
    public static Double debuffQuality(ParticipantState p) {
        return p.debuffs.isEmpty() ? null
                : p.debuffs.stream().mapToDouble(DebuffThrow::score).average().orElseThrow();
    }

    /** A block proves the shield even if it was gone before the fight started. */
    public static boolean hadShield(ParticipantState p) {
        return p.shieldInKit || p.shieldBlocks > 0;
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
     * Defensive play: shield blocks (0.6 for a plain one, 1 for a parry) and jump-resets on a soft curve (20% of
     * the hits taken gives 0.75, 40% is perfect), plus a bonus per blocked mace smash. The shield is judged only on
     * actual blocks, so fighting without one, or with one left in the hotbar for a totem, costs nothing. Null when
     * there was nothing to defend against.
     */
    public static Double defense(ParticipantState p) {
        int maceBlocks = p.count(Technique.MACE_BLOCK);
        if (p.shieldBlocks == 0 && maceBlocks == 0 && p.meleeHitsTaken < 3) return null;
        double sum = 0;
        int parts = 0;
        Double parry = shieldParryRate(p);
        if (parry != null) {
            sum += PLAIN_BLOCK + (1 - PLAIN_BLOCK) * parry;
            parts++;
        }
        Double jump = jumpResetRate(p);
        if (jump != null) {
            sum += softRate(jump, FULL_JUMP_RESET_RATE);
            parts++;
        }
        return clamp((parts == 0 ? 0 : sum / parts) + 0.25 * maceBlocks);
    }

    /** Mean ticks from a totem pop to the spare totem in hand; null without re-totems. */
    public static Double avgRetotemTicks(ParticipantState p) {
        return p.retotems == 0 ? null : (double) p.retotemTicks / p.retotems;
    }

    static Double judgedRetotemTicks(ParticipantState p) {
        return judgedRetotemTicks(avgRetotemTicks(p), p.retotems, p.failedRetotems);
    }

    /** Re-totem ticks for scoring, where a failed one counts as the slow mark (score 0); null with neither. */
    public static Double judgedRetotemTicks(Double avgTicks, int retotems, int failed) {
        if (avgTicks == null) return failed == 0 ? null : RETOTEM_SLOW_TICKS;
        int done = Math.max(1, retotems);
        return (avgTicks * done + RETOTEM_SLOW_TICKS * failed) / (done + failed);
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

    /** Rises fast and flattens out: 25% gives 0.66, 30% gives 0.75, 60% and more gives 1. */
    static double softRate(double rate) {
        return softRate(rate, FULL_STYLE_RATE);
    }

    private static double softRate(double rate, double full) {
        double missing = 1 - clamp(rate / full);
        return 1 - missing * missing;
    }

    /** Crit style for a bare crit rate, when nothing else is known. */
    public static double critScore(double critRate) {
        return softRate(critRate);
    }

    /** Crit rate on the soft curve, plus 0.1 per crit on a freshly broken shield. */
    public static double critScore(ParticipantState p) {
        return clamp(critScore(critRate(p)) + Math.min(STYLE_BONUS, 0.1 * p.punishCrits));
    }

    /** Longest streak: nothing for a single hit, full from 6 hits. */
    public static double comboLength(double maxCombo) {
        return clamp((maxCombo - 1) / 5.0);
    }

    /**
     * Share of melee hits inside combos on the same soft curve, limited by the longest streak: one lucky streak in a
     * long fight is a small share, one short streak in a short fight is short. Sprint hits add up to 0.2.
     */
    public static double comboScore(ParticipantState p) {
        if (p.meleeHits == 0) return 0;
        double control = Math.min(comboLength(p.maxCombo), softRate((double) p.comboHits / p.meleeHits));
        return clamp(control + STYLE_BONUS * clamp((double) p.sprintHits / p.meleeHits));
    }

    /**
     * Crits and combos exclude each other hit by hit (a sprint hit cannot be a crit), so the stronger style carries
     * the score. Mastering only one gives at most 0.75.
     */
    public static double styleScore(double critScore, double comboScore) {
        return DOMINANT_STYLE * Math.max(critScore, comboScore)
                + (1 - DOMINANT_STYLE) * Math.min(critScore, comboScore);
    }

    /**
     * Breaking a shield is worth 0.25, hitting the opponent before it is back another 0.5. Null when no opponent
     * blocked with a shield, or when this player had no axe to break it with. An actual break proves that there was
     * something to break it with, whatever the weapon.
     */
    public static Double shieldPlay(ParticipantState p) {
        if (p.shieldsDisabled == 0 && (p.hitsBlocked == 0 || !p.axeInKit)) return null;
        return clamp(0.25 * p.shieldsDisabled + 0.5 * p.punishedBreaks);
    }

    /** Armour wear of both sides at which pressure starts to count, and at which it has its full share. */
    static final double ARMOR_TRADE_FROM = 100;
    static final double ARMOR_TRADE_FULL = 400;

    /**
     * Damage ratio blended with the armour wear ratio. The share of the wear grows from 0 to armorTradeWeight with
     * the total wear, so only long fights feel it. Skipped when either side was hit without losing durability: an
     * opponent without armour has none to lose.
     */
    public static double damageTrade(ParticipantState p, PvpConfig c) {
        double ratio = damageRatio(p.dealt, p.taken);
        boolean comparable = (p.armorDurabilityDealt > 0 || p.hitsDealt == 0)
                && (p.armorDurabilityLost > 0 || p.hitsTaken == 0);
        if (!comparable) return ratio;
        double wear = p.armorDurabilityDealt + p.armorDurabilityLost;
        double share = c.armorTradeWeight * clamp((wear - ARMOR_TRADE_FROM) / (ARMOR_TRADE_FULL - ARMOR_TRADE_FROM));
        return ratio * (1 - share) + damageRatio(p.armorDurabilityDealt, p.armorDurabilityLost) * share;
    }

    /** Weight of a fight by how much of a fight it was: half by duration, half by hits exchanged. */
    public static double lengthWeight(double seconds, int hits, PvpConfig c) {
        double full = 0.5 * clamp(seconds / c.fullFightSeconds) + 0.5 * clamp((double) hits / c.fullFightHits);
        return c.quickFightMinWeight + (1 - c.quickFightMinWeight) * full;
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

    /** As above, without an opponent to compare with. */
    public static double resourceEfficiency(double consumedValue, double dealt, Double healEfficiency, PvpConfig c) {
        return resourceEfficiency(consumedValue, dealt, healEfficiency, 0, 0, c);
    }

    /**
     * As above, adjusted by how clean the heals were and by how much cheaper the damage was than the opponents'.
     * Both bonuses close a part of the gap to 1. Spending more than the opponents costs nothing here: a quickdropped
     * opponent spends nothing, and the winner's own cost is already judged.
     */
    public static double resourceEfficiency(double consumedValue, double dealt, Double healEfficiency,
                                            double opponentConsumedValue, double opponentDealt, PvpConfig c) {
        if (dealt <= 0) return 0;
        double costPer100 = consumedValue * 100.0 / dealt;
        double score = 1.0 / (1.0 + costPer100 / c.efficiencyCostReference);
        if (healEfficiency != null) {
            double clean = clamp(healEfficiency);
            score = clean >= NEUTRAL_HEALS
                    ? raise(score, CLEAN_HEAL_BONUS * (clean - NEUTRAL_HEALS) / (1 - NEUTRAL_HEALS))
                    : score * (1 - HEAL_WASTE_PENALTY * (NEUTRAL_HEALS - clean) / NEUTRAL_HEALS);
        }
        if (opponentConsumedValue > 0) {
            // own cost / opponents' cost, both per damage; opponents who dealt none have an infinite cost
            double relativeCost = consumedValue * opponentDealt / (opponentConsumedValue * dealt);
            double comparable = clamp(opponentConsumedValue / COMPARABLE_SPENDING);
            score = raise(score, THRIFT_BONUS * comparable * clamp(1 - relativeCost));
        }
        return score;
    }

    /** Closes this share of the gap between the score and 1. */
    private static double raise(double score, double share) {
        return score + (1 - score) * share;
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
        return fightScore(s, c, true);
    }

    private static double fightScore(FightSample s, PvpConfig c, boolean withConsistency) {
        PvpConfig.SkillWeights w = c.skillWeights;
        double other = w.damageRatio + w.mechanics + w.resourceEfficiency;
        double consistency = withConsistency || other <= 0 ? w.consistency : 0;
        double score = 1000 * (lift(s.damageRatio, 0.5 * s.opponentEdge) * w.damageRatio
                + lift(s.mechanics, 0.25 * s.opponentEdge) * w.mechanics
                + s.efficiency * w.resourceEfficiency + s.consistency * consistency) / (other + consistency);
        return s.scoreCeiling == null ? score : Math.min(score, s.scoreCeiling);
    }

    /** Holding one's own against a stronger opponent is worth more; being crushed (0) or perfect (1) stays as is. */
    private static double lift(double value, double strength) {
        return strength <= 0 ? value : value + strength * value * (1 - value);
    }

    /** True once the window says something about winning and surviving: repeat fights do not count. */
    public static boolean hasConsistency(List<FightSample> window, PvpConfig c) {
        return window.stream().filter(s -> !s.repeat).count() >= c.minFightsForConsistency;
    }

    /** Fights needed before the worst one can be called an outlier. */
    static final int OUTLIER_MIN_FIGHTS = 5;
    /** The worst fight starts to lose weight this far below the mean of the others, and has the lowest from the second. */
    static final double OUTLIER_FROM = 100;
    static final double OUTLIER_FULL = 300;

    /** Weighted average over the window, going easy on one bad fight; 0 without fights. */
    public static double skill(List<FightSample> samples, PvpConfig c) {
        List<FightSample> window = window(samples, c);
        boolean consistency = hasConsistency(window, c);
        double sum = 0;
        double weights = 0;
        double worst = Double.POSITIVE_INFINITY;
        double worstWeight = 0;
        for (FightSample s : window) {
            double score = fightScore(s, c, consistency);
            sum += score * s.weight;
            weights += s.weight;
            if (score < worst) {
                worst = score;
                worstWeight = s.weight;
            }
        }
        if (weights == 0) return 0;
        if (window.size() >= OUTLIER_MIN_FIGHTS && weights > worstWeight) {
            double others = (sum - worst * worstWeight) / (weights - worstWeight);
            double far = clamp((others - worst - OUTLIER_FROM) / (OUTLIER_FULL - OUTLIER_FROM));
            double removed = worstWeight * (1 - c.outlierFightWeight) * far;
            sum -= worst * removed;
            weights -= removed;
        }
        return sum / weights;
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
