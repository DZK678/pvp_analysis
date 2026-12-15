package dev.pvpanalysis.core.model;

import com.google.gson.annotations.SerializedName;

/** What a disconnect during a fight led to. */
public enum DisconnectStatus {
    /** Counted as a defeat. */
    @SerializedName("combat_log") COMBAT_LOG,
    /** Connection was lost, but the player came back within combatLogGraceSeconds. */
    @SerializedName("timeout_recovered") TIMEOUT_RECOVERED,
    /** Kick, shutdown, ignored timeout, too little damage or nobody left to fight. */
    @SerializedName("not_penalized") NOT_PENALIZED
}
