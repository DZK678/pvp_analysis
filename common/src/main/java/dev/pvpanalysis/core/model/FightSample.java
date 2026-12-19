package dev.pvpanalysis.core.model;

import java.util.Map;
import java.util.TreeMap;

/** Per-fight components kept in the profile, so Skill can be recomputed when config weights change. */
public final class FightSample {
    public long timestamp;
    /** 1 for a full fight, lower for a quickdrop, a repeat opponent or a win over a far weaker one. */
    public double weight = 1;
    /** Every opponent was on the anti-farm cooldown. */
    public boolean repeat;
    /** See OpponentScaling: -1 (far weaker opponents) .. 1 (far stronger), and the highest score of this fight. */
    public double opponentEdge;
    public Double scoreCeiling;
    public double damageRatio;
    public double mechanics;
    public double efficiency;
    public double consistency;

    // Raw numbers for averages
    public double damageDealt;
    public double damageTaken;
    public double critRate;
    /** The two fighting styles, 0..1; null in fights recorded before they existed. */
    public Double critScore;
    public Double comboScore;
    public int maxCombo;
    public double consumedValue;
    /** Null when not measured; the hit and re-totem counts weight the profile averages. */
    public Double avgAttackCharge;
    public int chargedHits;
    public Double avgRetotemTicks;
    public int retotems;
    /** Defense (parries, jump-resets, blocked smashes) and heal efficiency, 0..1; null when not measured. */
    public Double defense;
    public Double healEfficiency;
    public Map<String, Double> style = new TreeMap<>();
}
