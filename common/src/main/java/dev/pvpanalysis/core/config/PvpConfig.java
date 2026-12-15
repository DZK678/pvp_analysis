package dev.pvpanalysis.core.config;

import java.util.LinkedHashMap;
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
    /** When true, logging out in combat also kills the player (loot drops). */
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

    // Skill score
    public int skillWindow = 25;
    public int minFightsForTop = 5;
    public int topSize = 10;
    public SkillWeights skillWeights = new SkillWeights();
    /** Resource cost per 100 damage at which Resource Efficiency is exactly 0.5. */
    public double efficiencyCostReference = 150.0;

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
    public Webhook webhook = new Webhook();

    // Combat cost
    public double enchantLevelValue = 10.0;
    public double armorWearPointValue = 0.2;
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
    }

    public static final class Webhook {
        public boolean enabled = false;
        public String url = "";
        public String token = "";
        public int timeoutSeconds = 10;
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
        if (topSize < 1 || topSize > 100) return "topSize: 1..100";
        if (repeatOpponentCooldownMinutes < 0) return "repeatOpponentCooldownMinutes >= 0";
        if (!in(repeatFightSkillWeight, 0.05, 1)) return "repeatFightSkillWeight: 0.05..1";
        if (!in(gearPenaltyMax, 0, 1)) return "gearPenaltyMax: 0..1";
        if (!positive(efficiencyCostReference)) return "efficiencyCostReference > 0";
        double[] nonNegative = {combatLogMinDamage, minMutualDamage, minOneSidedDamage, minFightSeconds, afkSeconds,
                eloStart, eloKWin, eloKLoss, maxEloLoss, eloDecayPerDay, enchantLevelValue, armorWearPointValue, defaultItemValue};
        for (double d : nonNegative) {
            if (!in(d, 0, 1e9)) return "value must be >= 0";
        }
        if (eloDecayAfterDays < 0) return "eloDecayAfterDays >= 0";
        if (skillWeights == null || techniques == null || webhook == null || itemValues == null) return "missing section";
        SkillWeights w = skillWeights;
        if (!in(w.damageRatio, 0, 1e6) || !in(w.mechanics, 0, 1e6) || !in(w.resourceEfficiency, 0, 1e6)
                || !in(w.consistency, 0, 1e6)
                || !positive(w.damageRatio + w.mechanics + w.resourceEfficiency + w.consistency)) {
            return "skillWeights must be >= 0 with a positive sum";
        }
        Techniques t = techniques;
        if (t.breachSwapTicks < 0 || t.stunSlamTicks < 0 || t.shieldPunishTicks < 0 || t.windChargeTicks < 0
                || !in(t.minSlamFallDistance, 0, 1e6)) {
            return "techniques.* must be >= 0";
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

    private static boolean in(double v, double min, double max) {
        return v >= min && v <= max; // false for NaN
    }

    private static boolean positive(double v) {
        return v > 0 && v < Double.POSITIVE_INFINITY;
    }
}
