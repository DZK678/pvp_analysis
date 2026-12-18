package dev.pvpanalysis.core.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Persistent per-player data (players/&lt;uuid&gt;.json). */
public final class PlayerProfile {
    public UUID uuid;
    public String name;
    public double elo;
    public double peakElo;
    public double skill;
    /** Valid fights excluding repeats on cooldown; gates the leaderboard. */
    public int validFights;
    public int repeatFights;
    public int wins;
    public int losses;
    public int draws;
    public int combatLogs;
    public long lastFightAt;
    public long lastDecayAt;
    /** Oldest first. */
    public List<FightSample> samples = new ArrayList<>();
    /** Opponent to the time (epoch millis) of the last fight that started the anti-farm cooldown. */
    public Map<UUID, Long> opponentCooldowns = new HashMap<>();
    public Map<String, Integer> techniqueTotals = new HashMap<>();
    public CombatStyleProfile style = CombatStyleProfile.EMPTY;
    /** Derived from the skill window like style; null without data. */
    public Double avgAttackCharge;
    public Double avgRetotemTicks;

    public PlayerProfile() {
    }

    public PlayerProfile(UUID uuid, String name, double elo) {
        this.uuid = uuid;
        this.name = name;
        this.elo = elo;
        this.peakElo = elo;
    }
}
