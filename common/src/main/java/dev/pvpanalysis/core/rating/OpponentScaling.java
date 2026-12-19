package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.config.PvpConfig;

import java.util.List;

/**
 * How much a fight proves given the Skill of the opponents. Elo plays no part. Everything fades in with the number of
 * valid fights behind the Skill values, so unknown players change nothing.
 *
 * @param opponentSkill mean Skill of the known opponents, weighted by the damage exchanged; null when all are unknown
 * @param edge          -1 (opponents far weaker) .. 1 (far stronger), 0 when close or unknown
 * @param ceiling       highest score this fight can give; null for no limit
 */
public record OpponentScaling(Double opponentSkill, double edge, Double ceiling) {
    public static final OpponentScaling NONE = new OpponentScaling(null, 0, null);
    /** A Skill gap up to this is an even fight. */
    private static final double EVEN_GAP = 75;
    /** A Skill gap from this has the full effect. */
    private static final double FULL_GAP = 300;

    /** @param damage exchanged with this opponent in the fight, both ways */
    public record Opponent(double skill, int validFights, double damage) {
    }

    public static OpponentScaling of(double ownSkill, int ownFights, List<Opponent> opponents, PvpConfig c) {
        double damage = 0;
        double known = 0;
        double skill = 0;
        for (Opponent o : opponents) {
            double w = o.damage * confidence(o.validFights, c);
            damage += o.damage;
            known += w;
            skill += w * o.skill;
        }
        if (known <= 0) return NONE;
        skill /= known;
        double opponentsKnown = known / damage;
        double ownKnown = confidence(ownFights, c);

        double gap = skill - ownSkill;
        double size = SkillCalculator.clamp((Math.abs(gap) - EVEN_GAP) / (FULL_GAP - EVEN_GAP));
        double edge = Math.signum(gap) * size * Math.min(ownKnown, opponentsKnown);

        // Never below the Skill the player has already proven, so fighting a newcomer does not drag a veteran down
        double limit = Math.min(1000, Math.max(ownKnown * ownSkill, skill + c.opponentCeilingMargin));
        double ceiling = 1000 - opponentsKnown * (1000 - limit);
        return new OpponentScaling(skill, edge, ceiling >= 1000 ? null : ceiling);
    }

    /** 0 below opponentMinFights, then evenly up to 1 at opponentFullFights. */
    static double confidence(int validFights, PvpConfig c) {
        double before = c.opponentMinFights - 1;
        return SkillCalculator.clamp((validFights - before) / (c.opponentFullFights - before));
    }
}
