package dev.pvpanalysis.core.model;

import java.util.Map;
import java.util.TreeMap;

/** Per-fight components kept in the profile, so Skill can be recomputed when config weights change. */
public final class FightSample {
    public long timestamp;
    /** 1 for a normal fight, lower for a repeat opponent. */
    public double weight = 1;
    public double damageRatio;
    public double mechanics;
    public double efficiency;
    public double consistency;

    // Raw numbers for averages
    public double damageDealt;
    public double damageTaken;
    public double critRate;
    public int maxCombo;
    public double consumedValue;
    public Map<String, Double> style = new TreeMap<>();
}
