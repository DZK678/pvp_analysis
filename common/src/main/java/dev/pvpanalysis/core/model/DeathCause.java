package dev.pvpanalysis.core.model;

import com.google.gson.annotations.SerializedName;

/** What a participant died of, whoever gets the kill. */
public enum DeathCause {
    @SerializedName("player_melee") PLAYER_MELEE,
    @SerializedName("projectile") PROJECTILE,
    @SerializedName("explosion") EXPLOSION,
    @SerializedName("fall") FALL,
    @SerializedName("fire_lava") FIRE_LAVA,
    @SerializedName("void") VOID,
    @SerializedName("mob") MOB,
    /** The player's own explosion, arrow or potion. */
    @SerializedName("self") SELF,
    @SerializedName("other") OTHER
}
