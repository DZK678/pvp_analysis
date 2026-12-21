package dev.pvpanalysis.core.model;

import com.google.gson.annotations.SerializedName;

/** What closed a fight. */
public enum EndReason {
    /** A defeat left nobody to fight. */
    @SerializedName("death") DEATH,
    /** The combat tags ran out. */
    @SerializedName("timeout") TIMEOUT,
    @SerializedName("combat_log") COMBAT_LOG,
    /**
     * Broken off without a defeat or a penalty: a kick or a harmless leave. A voided fight ends like this too, but it
     * is never stored.
     */
    @SerializedName("cancel") CANCEL,
    /** The server stopped. */
    @SerializedName("shutdown") SHUTDOWN
}
