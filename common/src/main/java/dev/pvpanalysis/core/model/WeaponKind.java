package dev.pvpanalysis.core.model;

public enum WeaponKind {
    SWORD, AXE, MACE, TRIDENT, RANGED, OTHER;

    public static WeaponKind of(String itemId) {
        String path = itemId.substring(itemId.indexOf(':') + 1);
        if (path.endsWith("sword")) return SWORD;
        if (path.endsWith("pickaxe")) return OTHER;
        if (path.endsWith("axe")) return AXE;
        if (path.endsWith("mace")) return MACE;
        if (path.endsWith("trident")) return TRIDENT;
        if (path.endsWith("bow")) return RANGED;
        return OTHER;
    }

    public boolean isMelee() {
        return this == SWORD || this == AXE || this == MACE || this == TRIDENT;
    }
}
