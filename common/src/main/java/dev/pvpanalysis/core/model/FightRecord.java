package dev.pvpanalysis.core.model;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** One finished fight: a line of fights_history.jsonl and the webhook payload. Serialised in snake_case. */
public final class FightRecord {
    /** Raised when the fields of a record change; records without the field are version 1. */
    public static final int SCHEMA_VERSION = 4;

    public UUID fightId;
    /** When the fight was closed, epoch millis. Never decreases down the history file. */
    public long timestamp;
    public long startedAt;
    public double durationSeconds;
    /** "1v1" or "group". */
    public String type;
    /** True when the fight passed validation and counted for at least one rating. */
    public boolean valid;
    // Fields from schema version 2 on are boxed or objects: absent in older records, never a made-up 0
    public Integer schemaVersion;
    public String modVersion;
    /** See {@code DatasetExporter.balanceHash}. */
    public String balanceConfigHash;
    public EndReason endReason;
    /** Mean server tick time up to the last blow, whole milliseconds; null when not measured. */
    public Integer avgMspt;
    public List<Participant> participants = new ArrayList<>();

    public Participant participant(UUID uuid) {
        for (Participant p : participants) {
            if (p.uuid.equals(uuid)) return p;
        }
        return null;
    }

    public static final class Participant {
        public UUID uuid;
        public String name;
        public Outcome outcome;
        public boolean initiator;
        public boolean afk;
        public boolean combatLogged;
        /** Absent when the player stayed until the end. After several disconnects, the last one. */
        public DisconnectReason disconnectReason;
        public DisconnectStatus disconnectStatus;
        /** Last attacker when this player was defeated. */
        public UUID defeatedBy;
        public int kills;
        /** True when every opponent was on the anti-farm cooldown. */
        public boolean repeatOpponent;
        public boolean eloCounted;
        public boolean skillCounted;

        public double damageDealt;
        public double damageTaken;
        /** Share of all player damage dealt in this fight, 0..1. */
        public double damageShare;
        public Map<UUID, Double> damageTo = new TreeMap<>();
        public int meleeHits;
        public int crits;
        public double critRate;
        /** The two fighting styles Mechanics compares, 0..1; null in older records. */
        public Double critScore;
        public Double comboScore;
        /** Sprint knockback hits. */
        public int sprintHits;
        public int maxCombo;
        public int shieldsDisabled;
        /** Axe shield breaks followed by a melee hit inside shieldPunishTicks. */
        public int punishedBreaks;
        public int rangedShots;
        public int rangedHits;
        public double rangedAccuracy;
        public Map<String, Integer> techniques = new TreeMap<>();
        // Optional numbers are null (absent from the JSON) when the fight gave nothing to measure
        /** Mean attack cooldown charge of melee hits, 0..1. */
        public Double avgAttackCharge;
        public int spearHits;
        public double spearDamage;
        public double cartDamage;
        public int meleeHitsTaken;
        public int shieldBlocks;
        /** Blocks made within shieldParryMinTicks..shieldParryMaxTicks of raising the shield. */
        public int shieldParries;
        public Double shieldParryRate;
        public int jumpResets;
        public Double jumpResetRate;
        public Map<String, Double> fightStyle = new TreeMap<>();
        public CombatStyleProfile style;

        public List<ItemInfo> gear = List.of();
        public double gearValue;
        public Map<String, Integer> consumables = new TreeMap<>();
        public int totemsPopped;
        /** Spare totems taken in hand within retotemWindowTicks of a pop, and the mean ticks that took. */
        public int retotems;
        public Double avgRetotemTicks;
        /** Deaths within retotemFailTicks of a pop with a spare totem left in the inventory. */
        public int failedRetotems;
        /** Seen in the hotbar or the offhand during the fight; null in older records. */
        public Boolean shieldInKit;
        public Boolean axeInKit;
        /** Harmful splash and lingering potions thrown (Turtle Master excluded) and their mean score, 0..1. */
        public int debuffsThrown;
        /** Throws that reached neither an opponent nor the thrower. */
        public int debuffMisses;
        /** Throws that reached the thrower, with or without an opponent. */
        public int selfDebuffs;
        public Double debuffQuality;
        public int healsUsed;
        public int wastedHeals;
        public int enemyHeals;
        public Double healEfficiency;
        /** Armour durability lost to opponents' hits; repairs never subtract. */
        public int armorWear;
        /** Armour durability taken from opponents. */
        public int armorWearDealt;
        public int xpBottlesUsed;
        public double consumedValue;
        public List<LostItem> lostLoot = new ArrayList<>();
        public double lostLootValue;

        public double fightScore;
        /** Weight of this fight in Skill Score. */
        public Double skillWeight;
        /** Mean Skill of the opponents before the fight; null when none had enough valid fights. */
        public Double opponentSkill;
        public double skillBefore;
        public double skillAfter;
        public double eloBefore;
        public double eloAfter;
        /** Tier name (LT6..HT1 or UNRANKED) after this fight. */
        public String tier;

        // Diagnostics for offline calibration (schema version 2); none of them takes part in a rating
        /** Damage dealt by {@link DamageBucket}. */
        public Map<String, Double> damageByKind;
        /** Null for a player who did not die. */
        public DeathCause deathCause;
        /** Of the blow that killed; null when no other player dealt it. */
        public DamageBucket killingBlowKind;
        /** Damage from the world and mobs, and from the player's own doing; neither is in damageTaken. */
        public Double unattributedDamageTaken;
        public Double selfDamage;
        public StartLoadout startLoadout;
        /** In steps of 25 ms. */
        public Integer pingAvgMs;
        public Integer pingMaxMs;
        /** From the start of the fight to this player's first damaging hit. */
        public Integer firstHitMs;
        /** Health / max health, without absorption; the end is the moment of the fight's last blow. */
        public Double minHpFraction;
        public Double endHpFraction;
        @SerializedName("ticks_below_30pct")
        public Integer ticksBelow30pct;
        @SerializedName("damage_dealt_below_30pct")
        public Double damageDealtBelow30pct;
        /** Between this player's own damaging hits. */
        public Integer hitIntervalAvgMs;
        public Integer hitIntervalMedianMs;
        /** From being hit to hitting that opponent back. */
        public Integer counterHitMedianMs;
        public Integer glideTicks;
        public Integer pearlsUsed;
        public Integer crystalsPlaced;
        public Integer anchorsCharged;

        // Schema version 3, also diagnostics only: behaviour while exposed. Filled by Telemetry, read by nothing
        public Integer shieldDisablesTaken;
        public Double damageTakenShieldDisabled;
        @SerializedName("melee_hits_below_30pct")
        public Integer meleeHitsBelow30pct;
        @SerializedName("crits_below_30pct")
        public Integer critsBelow30pct;
        @SerializedName("avg_attack_charge_below_30pct")
        public Double avgAttackChargeBelow30pct;
        @SerializedName("avg_attack_charge_above_30pct")
        public Double avgAttackChargeAbove30pct;
        public Integer consumesFinished;
        public Integer consumesInterrupted;
        public Double damageTakenConsuming;
        public Integer maxComboTaken;
        public Integer combosTaken;
        public Integer comboTakenAvgMs;
        public Integer waterTicks;
        public Integer totemlessThreatTicks;
        public Integer totemlessThreatTicksWithSpare;
        public Integer maceSmashes;
        public Integer maceMisses;
        public Integer maceMissesPunished;
        public Double maceMissFallDamage;
        public Double maceMissDamageTaken;
        /** Keyed by {@link Vulnerability}. */
        public Map<String, Integer> opponentWindows;
        public Map<String, Integer> opponentWindowsConverted;

        // Schema version 4, also diagnostics only: the connection and the precision of the melee. Filled by
        // Telemetry, read by nothing. Distances are blocks from the eyes to the hitbox
        /** Answered probes; pingAvgMs is vanilla's own, much slower estimate. */
        public Integer rttSamples;
        public Integer rttMedianMs;
        public Integer rttP95Ms;
        public Integer rttJitterMs;
        /** Melee attacks that touched an opponent, damaging or not, and swings into the air at one. */
        public Integer swingAttacks;
        public Integer swingMisses;
        public Double swingAccuracy;
        /** Charged hits after an earlier hit had ended the sprint, and those that were sprint hits again. */
        public Integer sprintResetChances;
        public Integer sprintResetHits;
        public Integer sprintResetAvgMs;
        /** As the server saw it. */
        public Integer distanceHits;
        public Double hitDistanceAvg;
        /** As the attacker saw it: an estimate, never evidence against a player. */
        public Integer rewoundHits;
        public Double hitDistanceRewoundAvg;
        public Integer rewoundHitsBeyondReach;
        /** How much further away the attacker was for the victim than the victim for the attacker. */
        public Integer asymmetryHits;
        public Double distanceAsymmetryAvg;
        public Integer outrangingHits;
    }

    public static final class LostItem {
        public String id;
        public int count;
        public double value;

        public LostItem(String id) {
            this.id = id;
        }
    }
}
