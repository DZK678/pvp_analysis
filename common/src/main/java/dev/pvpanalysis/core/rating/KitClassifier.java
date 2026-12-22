package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.WeaponKind;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Puts one participant's fight into exactly one {@link CombatKit}. The first rule that matches wins: dominant special
 * damage, an unused crystal kit, SMP supplies, axe and shield, sword. Reads only what the oldest records have too, so
 * a fight gets the same kit when it ends and when an old profile is backfilled; never the telemetry fields.
 *
 * <p>Kits are stored in the profile samples. Changing a rule needs another {@code PlayerProfile.SCHEMA_VERSION} and a
 * backfill that also reclassifies samples that already have a kit.
 */
public final class KitClassifier {
    /** Share of the player's own damage from which crystals, the mace or the spear decide the kit. */
    static final double SPECIAL_SHARE = 0.35;
    /** Below this much damage dealt, what was carried tells more than what was hit with. */
    static final double MIN_DAMAGE = 4;
    /** Different kinds of supplies that make a kit SMP. */
    static final int SMP_SUPPLIES = 2;

    /** Item id to supply group; items of one group count once. */
    private static final Map<String, String> SUPPLIES = Map.ofEntries(
            Map.entry("minecraft:totem_of_undying", "totem"),
            Map.entry("minecraft:golden_apple", "golden_apple"),
            Map.entry("minecraft:enchanted_golden_apple", "golden_apple"),
            Map.entry("minecraft:ender_pearl", "ender_pearl"),
            Map.entry("minecraft:potion", "potion"),
            Map.entry("minecraft:splash_potion", "potion"),
            Map.entry("minecraft:lingering_potion", "potion"),
            Map.entry("minecraft:experience_bottle", "experience_bottle"),
            Map.entry("minecraft:wind_charge", "wind_charge"),
            Map.entry("minecraft:cobweb", "cobweb"));

    private KitClassifier() {
    }

    /** Sets what a sample needs for per-kit statistics; the same for a new fight and for one read from the history. */
    public static void describe(FightSample sample, FightRecord.Participant p) {
        sample.kit = classify(p);
        sample.outcome = p.outcome;
        sample.techniques = p.techniques == null || p.techniques.isEmpty() ? null : p.techniques;
    }

    /** The kit of this fight, or null when nothing fits: then it counts only in the overall statistics. */
    public static CombatKit classify(FightRecord.Participant p) {
        CombatKit special = dominantDamage(p);
        if (special != null) return special;

        List<ItemInfo> gear = p.gear == null ? List.of() : p.gear;
        if (p.damageDealt < MIN_DAMAGE && carries(gear, "minecraft:end_crystal")
                && (carries(gear, "minecraft:obsidian") || carries(gear, "minecraft:respawn_anchor"))) {
            return CombatKit.CRYSTAL;
        }
        if (supplies(gear, p.consumables) >= SMP_SUPPLIES) return CombatKit.SMP;

        boolean axe = Boolean.TRUE.equals(p.axeInKit) || carries(gear, WeaponKind.AXE);
        boolean sword = carries(gear, WeaponKind.SWORD);
        boolean shield = Boolean.TRUE.equals(p.shieldInKit) || carries(gear, "minecraft:shield")
                || p.shieldsDisabled > 0;
        if (axe && (shield || !sword)) return CombatKit.AXE_SHIELD;
        return sword ? CombatKit.SWORD : null;
    }

    private static CombatKit dominantDamage(FightRecord.Participant p) {
        // Anchors are explosives too; TNT minecarts are, but say nothing about crystals
        // Shares have three decimals: rounding the difference keeps it comparable
        double crystal = StyleCalculator.round(Math.max(0, share(p, "explosives") - share(p, "cart")));
        double mace = share(p, "mace");
        double spear = share(p, "spear");
        double largest = Math.max(crystal, Math.max(mace, spear));
        if (largest < SPECIAL_SHARE) return null;
        return crystal == largest ? CombatKit.CRYSTAL : mace == largest ? CombatKit.MACE : CombatKit.SPEAR;
    }

    /** Share of the player's own damage; 0 in records from before it was measured. */
    private static double share(FightRecord.Participant p, String style) {
        return p.fightStyle == null ? 0 : p.fightStyle.getOrDefault(style, 0.0);
    }

    private static int supplies(List<ItemInfo> gear, Map<String, Integer> consumables) {
        Set<String> groups = new HashSet<>();
        for (ItemInfo item : gear) {
            if (item.id() != null && SUPPLIES.containsKey(item.id())) groups.add(SUPPLIES.get(item.id()));
        }
        if (consumables != null) {
            for (String id : consumables.keySet()) if (SUPPLIES.containsKey(id)) groups.add(SUPPLIES.get(id));
        }
        return groups.size();
    }

    private static boolean carries(List<ItemInfo> gear, String id) {
        return gear.stream().anyMatch(i -> id.equals(i.id()));
    }

    private static boolean carries(List<ItemInfo> gear, WeaponKind kind) {
        return gear.stream().anyMatch(i -> i.id() != null && i.weaponKind() == kind);
    }
}
