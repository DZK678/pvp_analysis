package dev.pvpanalysis.core.model;

import com.google.gson.annotations.SerializedName;

/**
 * What a participant fought with, decided once per fight by {@code KitClassifier}. The order is the order of the tabs
 * and of ties. "Overall" is only a tab, never a constant here, so no fight can be stored as one.
 */
public enum CombatKit {
    @SerializedName("crystal") CRYSTAL("crystal"),
    @SerializedName("mace") MACE("mace"),
    @SerializedName("spear") SPEAR("spear"),
    @SerializedName("smp") SMP("smp"),
    @SerializedName("axe_shield") AXE_SHIELD("axe_shield"),
    @SerializedName("sword") SWORD("sword");

    /** Stable snake_case key for JSON, commands and translations. */
    public final String key;

    CombatKit(String key) {
        this.key = key;
    }

    /** The kit with this key, or null: a key of another mod version may be unknown. */
    public static CombatKit byKey(String key) {
        for (CombatKit k : values()) {
            if (k.key.equals(key)) return k;
        }
        return null;
    }
}
