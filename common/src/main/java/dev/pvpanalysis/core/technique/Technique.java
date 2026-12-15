package dev.pvpanalysis.core.technique;

/** Detected techniques; the weight feeds the Mechanics component of Skill Score. */
public enum Technique {
    BREACH_SWAP(1.0),
    STUN_SLAM(1.5),
    WIND_CHARGE_MACE(1.0),
    SHIELD_PUNISH(1.0),
    CRYSTAL_BURST(0.3),
    ANCHOR_BURST(0.3),
    /** A 3+ hit combo. Weight 0: combo length is scored separately. */
    COMBO(0.0);

    public final double weight;

    Technique(double weight) {
        this.weight = weight;
    }
}
