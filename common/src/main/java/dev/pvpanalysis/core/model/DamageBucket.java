package dev.pvpanalysis.core.model;

import com.google.gson.annotations.SerializedName;

import java.util.Locale;

/** The disjoint parts of {@code damage_by_kind}: together they add up to the damage dealt. */
public enum DamageBucket {
    /** Every melee hit but a mace hit, spears included. */
    @SerializedName("melee") MELEE,
    @SerializedName("ranged") RANGED,
    @SerializedName("crystal") CRYSTAL,
    @SerializedName("anchor") ANCHOR,
    @SerializedName("cart") CART,
    @SerializedName("mace") MACE,
    @SerializedName("other") OTHER;

    public static DamageBucket of(DamageKind kind, ItemInfo weapon, boolean spear) {
        return switch (kind) {
            case MELEE -> !spear && weapon.weaponKind() == WeaponKind.MACE ? MACE : MELEE;
            case RANGED -> RANGED;
            case CRYSTAL -> CRYSTAL;
            case ANCHOR -> ANCHOR;
            case CART -> CART;
            case OTHER -> OTHER;
        };
    }

    /** The key in {@code damage_by_kind}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
