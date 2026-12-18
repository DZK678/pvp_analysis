package dev.pvpanalysis.core.model;

public enum DamageKind {
    MELEE, RANGED, CRYSTAL, ANCHOR,
    /** An exploding TNT minecart. */
    CART,
    OTHER;

    public boolean isExplosion() {
        return this == CRYSTAL || this == ANCHOR || this == CART;
    }
}
