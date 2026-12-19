package dev.pvpanalysis.core.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** One finished fight: a line of fights_history.jsonl and the webhook payload. Serialised in snake_case. */
public final class FightRecord {
    public UUID fightId;
    /** When the fight was closed, epoch millis. Never decreases down the history file. */
    public long timestamp;
    public long startedAt;
    public double durationSeconds;
    /** "1v1" or "group". */
    public String type;
    /** True when the fight passed validation and counted for at least one rating. */
    public boolean valid;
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
