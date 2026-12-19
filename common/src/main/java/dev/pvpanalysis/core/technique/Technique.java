package dev.pvpanalysis.core.technique;

/**
 * Detected techniques; the weight feeds the Mechanics component of Skill Score. Weight 0 means the technique is
 * scored by a dedicated part of Mechanics instead (combo length, defense).
 */
public enum Technique {
    BREACH_SWAP(1.0),
    STUN_SLAM(1.5),
    WIND_CHARGE_MACE(1.0),
    SHIELD_PUNISH(1.0),
    CRYSTAL_BURST(0.3),
    ANCHOR_BURST(0.3),
    /** A 3+ hit combo. */
    COMBO(0.0),
    /** Mace smash while gliding or right after the elytra closed. */
    ELYTRA_MACE(1.5),
    /** Two or more mace smashes in a row without touching the ground. */
    WIND_BURST_CHAIN(1.5),
    /** Ender pearl teleport followed by a mace hit. */
    PEARL_MACE(1.0),
    /** A falling mace smash stopped with a shield. Scored as defense. */
    MACE_BLOCK(0.0),
    /** A shield raised just in time to block a hit. Scored as defense. */
    SHIELD_PARRY(0.0),
    /** A jump right after taking melee damage, to cut the knockback. Scored as defense. */
    JUMP_RESET(0.0),
    /** An opponent got stuck in a cobweb placed next to them. */
    COBWEB_TRAP(0.5),
    /** Spear hit from far melee range. */
    SPEAR_JAB(0.25),
    /** Hit with a raised spear, or any spear hit while closing in fast. */
    SPEAR_CHARGE(1.0),
    /** Thrown forward by a spear into a spear hit. The hit itself is scored elsewhere, so it is worth little. */
    SPEAR_LUNGE(0.1),
    /** Spear hit, then a mace hit on the same target. */
    SPEAR_MACE_COMBO(1.5),
    CART_BURST(0.3);

    public final double weight;

    Technique(double weight) {
        this.weight = weight;
    }
}
