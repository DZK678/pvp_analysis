package dev.pvpanalysis.core.model;

import java.util.UUID;

/**
 * One damaging hit between two players.
 *
 * @param amount       health + absorption actually removed
 * @param armorWear    armour durability the victim lost to this hit
 * @param attackCharge attack cooldown (0..1) when the swing started; NaN when unknown or not a swing
 * @param sprint       a sprint knockback hit; vanilla ends the sprint with it, so each one after the first is a reset
 * @param spear        the weapon is a spear (vanilla 1.21.11+ or any backport, see spearItemPatterns)
 * @param spearRaised the spear was held up in use (a charge), not jabbed or swung
 * @param distance     attacker's eyes to the victim's hitbox, blocks
 * @param closingSpeed how fast the two were approaching each other, blocks per second (negative: moving apart)
 * @param victimConsuming the victim was eating or drinking when hit
 */
public record Hit(UUID attacker, UUID victim, double amount, DamageKind kind, ItemInfo weapon,
                  double fallDistance, int armorWear, double attackCharge, boolean sprint, boolean spear,
                  boolean spearRaised, double distance, double closingSpeed, boolean victimConsuming) {
    /** A hit without swing or movement details. */
    public Hit(UUID attacker, UUID victim, double amount, DamageKind kind, ItemInfo weapon,
               double fallDistance, int armorWear) {
        this(attacker, victim, amount, kind, weapon, fallDistance, armorWear, Double.NaN, false, false, false, 0, 0, false);
    }
}
