package dev.pvpanalysis.core.config;

import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.technique.SpearMatcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plain config object. Every field can be changed live via {@code /pvp config <key> <value>}. */
public final class PvpConfig {
    // Privacy
    /** When true, players never get any unsolicited message about tracking. */
    public boolean silentTracking = true;
    /** Permission level needed to query your own data. */
    public int commandPermissionLevel = 0;
    /** Permission level needed to query other players' data. */
    public int viewOthersPermissionLevel = 2;

    // Combat session
    public int combatTimeoutSeconds = 25;
    /** When true, logging out in combat also kills the player (loot drops), except in a spar. */
    public boolean killOnCombatLog = false;
    /** How long a player whose connection was lost may take to come back without a penalty. */
    public int combatLogGraceSeconds = 45;
    /** When true, a lost connection is only recorded and never penalised. */
    public boolean ignoreTimeoutCombatLog = false;
    /** Damage dealt + taken from which leaving counts as combat logging; an exchange of hits always counts. */
    public double combatLogMinDamage = 8.0;

    // Fight validation
    public double minMutualDamage = 4.0;
    public double minOneSidedDamage = 14.0;
    public double minFightSeconds = 3.0;
    public double afkSeconds = 5.0;
    public int repeatOpponentCooldownMinutes = 15;
    public double repeatFightSkillWeight = 0.25;

    // Fights that never count
    /** Fights with gear, effects or attributes beyond vanilla limits are not rated or stored. */
    public boolean ignoreOpGear = true;
    /** Fake players (server-side bodies without a real client) are not rated or stored: they count as mobs. */
    public boolean ignoreFakePlayers = true;
    /** Highest attack damage of a weapon without enchantments; a netherite axe has 10, a mace 6. */
    public double maxWeaponAttackDamage = 15.0;

    // Sparring
    /** Allows /pvp spar; turning it off ends running spars. A fight in progress keeps its kind. */
    public boolean sparEnabled = true;
    public int sparDurationMinutes = 30;
    public int sparInviteTimeoutSeconds = 60;

    // Diagnostics
    /**
     * Pings players in combat to measure their real round trip time; it shapes no score. Turn it off where another
     * mod objects to extra pings.
     */
    public boolean measureLatency = true;

    // Skill score
    public int skillWindow = 25;
    public int minFightsForTop = 5;
    public int topSize = 10;
    public SkillWeights skillWeights = new SkillWeights();
    /** Weight of the shortest quickdrop in Skill Score; a fight reaches 1 at fullFightSeconds and fullFightHits. */
    public double quickFightMinWeight = 0.35;
    public double fullFightSeconds = 30.0;
    /** Damaging hits of both sides that make a full fight. */
    public int fullFightHits = 16;
    /** Consistency (wins and survival) is left out of Skill Score until the window holds this many fights. */
    public int minFightsForConsistency = 5;
    /** Weight of the single worst fight when it is far below the rest of 5+ fights; 1 turns this off. */
    public double outlierFightWeight = 0.35;
    /** Largest share armour pressure may take in Damage Ratio, reached in long fights; 0 turns it off. */
    public double armorTradeWeight = 0.30;
    /** An opponent's Skill starts to count from this many valid fights and counts fully from opponentFullFights. */
    public int opponentMinFights = 3;
    public int opponentFullFights = 5;
    /** A fight cannot score higher than the opponents' Skill plus this (or the Skill already proven, if higher). */
    public double opponentCeilingMargin = 250.0;
    /** Weight of a win over a far weaker opponent. */
    public double weakOpponentWeight = 0.5;
    /** Valid fights needed before a player gets a tier; fewer means UNRANKED. */
    public int minFightsForTier = 5;
    /** Lowest Skill Score of each tier, LT6 to HT1, strictly increasing. */
    public Map<String, Double> tierThresholds = defaultTierThresholds();
    /** Value of consumables per 100 damage at which Resource Efficiency is exactly 0.5, before its bonuses. */
    public double efficiencyCostReference = 300.0;

    // Soft Elo
    public double eloStart = 1000.0;
    public double eloKWin = 24.0;
    public double eloKLoss = 12.0;
    public double maxEloLoss = 15.0;
    public boolean gearPenaltyEnabled = false;
    /** Largest fraction of an Elo change the gear penalty may remove. */
    public double gearPenaltyMax = 0.5;
    public boolean eloDecayEnabled = false;
    public int eloDecayAfterDays = 14;
    public double eloDecayPerDay = 2.0;

    public Techniques techniques = new Techniques();
    /**
     * Item ids treated as spears, as globs ({@code *} = anything). Items in the tag {@code #pvp_analysis:spears}
     * count too. Covers the vanilla spear of 1.21.11+ and backport mods on 1.21.1 without depending on them.
     */
    public List<String> spearItemPatterns = new ArrayList<>(List.of("minecraft:*_spear", "*:spear", "*:*_spear"));
    /**
     * Instant health above this share of max health is wasted. So is a golden apple, but only when absorption and
     * saturation were full too.
     */
    public double healWasteHealthFraction = 0.85;
    public Webhook webhook = new Webhook();

    // Combat cost
    public double enchantLevelValue = 10.0;
    /** Price of one lost armour point in the spent value; 0 because Damage Ratio already judges the wear. */
    public double armorWearPointValue = 0.0;
    public double defaultItemValue = 0.0;
    public Map<String, Double> itemValues = defaultItemValues();

    public static final class SkillWeights {
        public double damageRatio = 0.35;
        public double mechanics = 0.30;
        public double resourceEfficiency = 0.20;
        public double consistency = 0.15;
    }

    public static final class Techniques {
        public int breachSwapTicks = 3;
        public int stunSlamTicks = 30;
        public int shieldPunishTicks = 20;
        public int windChargeTicks = 60;
        public double minSlamFallDistance = 1.5;
        /** Mace smash at most this long after gliding stopped (or while still gliding). */
        public int elytraMaceTicks = 10;
        /** Longest gap between two airborne mace smashes of one Wind Burst chain. */
        public int windBurstChainTicks = 60;
        public int pearlMaceTicks = 30;
        /**
         * A block this soon after raising the shield is a parry; vanilla shields only block from tick 5. Seven ticks
         * (0.35 s) leave room for the ping.
         */
        public int shieldParryMinTicks = 2;
        public int shieldParryMaxTicks = 11;
        public int jumpResetTicks = 4;
        /** How close to an opponent a cobweb has to be placed to become a trap; it counts once it catches one. */
        public double cobwebTrapRadius = 2.5;
        public double spearJabMinDistance = 2.5;
        /** Closing speed (blocks per second) from which a jab is a charge too; sprinting is about 5.6. */
        public double spearChargeMinSpeed = 8.0;
        public int spearMaceComboTicks = 30;
        /** A spear hit at most this long after a lunge makes the lunge count. */
        public int spearLungeHitTicks = 20;
        /** A spare totem taken in hand this soon after a pop is a re-totem; later it is a choice and not timed. */
        public int retotemWindowTicks = 60;
        /** Dying this soon after a pop with the spare still in the inventory is a failed re-totem. */
        public int retotemFailTicks = 100;
    }

    public static final class Webhook {
        public boolean enabled = false;
        public String url = "";
        public String token = "";
        public int timeoutSeconds = 10;
    }

    private static Map<String, Double> defaultTierThresholds() {
        Map<String, Double> t = new LinkedHashMap<>();
        // LT, MT, HT for 6 down to 1; the steps never grow towards the top
        double[] values = {0, 90, 175, 250, 320, 385, 450, 510, 570, 630, 685, 735, 785, 830, 870, 905, 930, 950};
        PvpTier[] tiers = PvpTier.ranked();
        for (int i = 0; i < tiers.length; i++) t.put(tiers[i].name(), values[i]);
        return t;
    }

    private static Map<String, Double> defaultItemValues() {
        Map<String, Double> v = new LinkedHashMap<>();
        v.put("minecraft:totem_of_undying", 100.0);
        v.put("minecraft:enchanted_golden_apple", 250.0);
        v.put("minecraft:golden_apple", 15.0);
        v.put("minecraft:ender_pearl", 5.0);
        v.put("minecraft:wind_charge", 2.0);
        v.put("minecraft:potion", 8.0);
        v.put("minecraft:splash_potion", 10.0);
        v.put("minecraft:lingering_potion", 15.0);
        v.put("minecraft:experience_bottle", 2.0);
        v.put("minecraft:end_crystal", 15.0);
        v.put("minecraft:respawn_anchor", 30.0);
        v.put("minecraft:glowstone", 2.0);
        v.put("minecraft:obsidian", 2.0);
        for (String piece : new String[]{"helmet", "chestplate", "leggings", "boots"}) {
            v.put("minecraft:netherite_" + piece, 300.0);
            v.put("minecraft:diamond_" + piece, 80.0);
            v.put("minecraft:iron_" + piece, 15.0);
        }
        for (String tool : new String[]{"sword", "axe", "pickaxe", "shovel", "hoe"}) {
            v.put("minecraft:netherite_" + tool, 250.0);
            v.put("minecraft:diamond_" + tool, 40.0);
            v.put("minecraft:iron_" + tool, 8.0);
        }
        v.put("minecraft:mace", 500.0);
        v.put("minecraft:trident", 200.0);
        v.put("minecraft:elytra", 400.0);
        v.put("minecraft:shield", 5.0);
        v.put("minecraft:bow", 10.0);
        v.put("minecraft:crossbow", 10.0);
        v.put("minecraft:shulker_box", 50.0);
        v.put("minecraft:netherite_ingot", 200.0);
        v.put("minecraft:diamond", 10.0);
        v.put("minecraft:diamond_block", 90.0);
        return v;
    }

    /** Returns an error message, or null when the config is usable. */
    public String validate() {
        if (combatTimeoutSeconds < 1 || combatTimeoutSeconds > 3600) return "combatTimeoutSeconds: 1..3600";
        if (combatLogGraceSeconds < 0 || combatLogGraceSeconds > 3600) return "combatLogGraceSeconds: 0..3600";
        if (commandPermissionLevel < 0 || commandPermissionLevel > 4) return "commandPermissionLevel: 0..4";
        if (viewOthersPermissionLevel < 0 || viewOthersPermissionLevel > 4) return "viewOthersPermissionLevel: 0..4";
        if (skillWindow < 1 || skillWindow > 100) return "skillWindow: 1..100";
        if (minFightsForTop < 1) return "minFightsForTop >= 1";
        if (minFightsForTier < 0) return "minFightsForTier >= 0";
        if (topSize < 1 || topSize > 100) return "topSize: 1..100";
        if (repeatOpponentCooldownMinutes < 0) return "repeatOpponentCooldownMinutes >= 0";
        if (!in(maxWeaponAttackDamage, 1, 1e6)) return "maxWeaponAttackDamage: 1..1000000";
        if (sparDurationMinutes < 1 || sparDurationMinutes > 1440) return "sparDurationMinutes: 1..1440";
        if (sparInviteTimeoutSeconds < 5 || sparInviteTimeoutSeconds > 3600) {
            return "sparInviteTimeoutSeconds: 5..3600";
        }
        if (!in(repeatFightSkillWeight, 0.05, 1)) return "repeatFightSkillWeight: 0.05..1";
        if (!in(quickFightMinWeight, 0.05, 1)) return "quickFightMinWeight: 0.05..1";
        if (!in(fullFightSeconds, 1, 3600)) return "fullFightSeconds: 1..3600";
        if (fullFightHits < 1) return "fullFightHits >= 1";
        if (minFightsForConsistency < 0) return "minFightsForConsistency >= 0";
        if (!in(outlierFightWeight, 0, 1)) return "outlierFightWeight: 0..1";
        if (!in(armorTradeWeight, 0, 1)) return "armorTradeWeight: 0..1";
        if (opponentMinFights < 1 || opponentFullFights < opponentMinFights) {
            return "1 <= opponentMinFights <= opponentFullFights";
        }
        if (!in(opponentCeilingMargin, 0, 1000)) return "opponentCeilingMargin: 0..1000";
        if (!in(weakOpponentWeight, 0.05, 1)) return "weakOpponentWeight: 0.05..1";
        if (!in(gearPenaltyMax, 0, 1)) return "gearPenaltyMax: 0..1";
        if (!positive(efficiencyCostReference)) return "efficiencyCostReference > 0";
        double[] nonNegative = {combatLogMinDamage, minMutualDamage, minOneSidedDamage, minFightSeconds, afkSeconds,
                eloStart, eloKWin, eloKLoss, maxEloLoss, eloDecayPerDay, enchantLevelValue, armorWearPointValue, defaultItemValue};
        for (double d : nonNegative) {
            if (!in(d, 0, 1e9)) return "value must be >= 0";
        }
        if (eloDecayAfterDays < 0) return "eloDecayAfterDays >= 0";
        if (skillWeights == null || techniques == null || webhook == null || itemValues == null
                || spearItemPatterns == null || tierThresholds == null) return "missing section";
        String tierError = validateTiers();
        if (tierError != null) return tierError;
        if (!in(healWasteHealthFraction, 0, 1)) return "healWasteHealthFraction: 0..1";
        for (String p : spearItemPatterns) {
            if (!SpearMatcher.isValidPattern(p)) return "spearItemPatterns: namespace:path with * wildcards, got " + p;
        }
        SkillWeights w = skillWeights;
        if (!in(w.damageRatio, 0, 1e6) || !in(w.mechanics, 0, 1e6) || !in(w.resourceEfficiency, 0, 1e6)
                || !in(w.consistency, 0, 1e6)
                || !positive(w.damageRatio + w.mechanics + w.resourceEfficiency + w.consistency)) {
            return "skillWeights must be >= 0 with a positive sum";
        }
        Techniques t = techniques;
        int[] windows = {t.breachSwapTicks, t.stunSlamTicks, t.shieldPunishTicks, t.windChargeTicks, t.elytraMaceTicks,
                t.windBurstChainTicks, t.pearlMaceTicks, t.shieldParryMinTicks, t.shieldParryMaxTicks, t.jumpResetTicks,
                t.spearMaceComboTicks, t.spearLungeHitTicks, t.retotemWindowTicks, t.retotemFailTicks};
        for (int window : windows) {
            if (window < 0) return "techniques.* must be >= 0";
        }
        double[] distances = {t.minSlamFallDistance, t.cobwebTrapRadius, t.spearJabMinDistance, t.spearChargeMinSpeed};
        for (double d : distances) {
            if (!in(d, 0, 1e6)) return "techniques.* must be >= 0";
        }
        if (t.shieldParryMinTicks > t.shieldParryMaxTicks) {
            return "techniques.shieldParryMinTicks <= shieldParryMaxTicks";
        }
        if (webhook.timeoutSeconds < 1 || webhook.timeoutSeconds > 120) return "webhook.timeoutSeconds: 1..120";
        if (webhook.url == null || webhook.token == null) return "webhook.url/token must be strings";
        if (!webhook.url.isEmpty() && !webhook.url.startsWith("http://") && !webhook.url.startsWith("https://")) {
            return "webhook.url must start with http:// or https://";
        }
        if (webhook.token.chars().anyMatch(c -> c < 32 || c > 126)) return "webhook.token: printable ASCII only";
        for (Map.Entry<String, Double> e : itemValues.entrySet()) {
            if (e.getValue() == null || !in(e.getValue(), 0, 1e9)) return "itemValues." + e.getKey() + " >= 0";
        }
        return null;
    }

    private String validateTiers() {
        double previous = -1;
        for (PvpTier tier : PvpTier.ranked()) {
            Double t = tierThresholds.get(tier.name());
            if (t == null) return "tierThresholds." + tier.name() + " is missing";
            if (!in(t, 0, 1000)) return "tierThresholds." + tier.name() + ": 0..1000";
            if (t <= previous) return "tierThresholds must increase from LT6 to HT1";
            previous = t;
        }
        if (tierThresholds.size() != PvpTier.ranked().length) return "tierThresholds: only LT6..HT1 allowed";
        return null;
    }

    private static boolean in(double v, double min, double max) {
        return v >= min && v <= max; // false for NaN
    }

    private static boolean positive(double v) {
        return v > 0 && v < Double.POSITIVE_INFINITY;
    }
}
