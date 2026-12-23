package dev.pvpanalysis.core.model;

/**
 * How far apart two players were at a melee hit, each time from the eyes of one to the hitbox of the other, in
 * blocks; NaN when unknown.
 *
 * @param server        as the server sees it at that moment
 * @param seen          to the victim where the attacker saw them
 * @param back          to the attacker where the victim saw them, at the same moment
 * @param attackerReach how far the attacker can hit
 * @param victimReach   how far the victim can hit
 */
public record HitReach(double server, double seen, double back, double attackerReach, double victimReach) {
}
