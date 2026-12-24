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
 * Puts one participant's fight into exactly one {@link CombatKit}. The first rule that matches wins:
 * <ol>
 * <li>a special weapon that did its part: crystals and anchors, the mace or the spear. Each is judged by its share of
 * the player's own damage and, where the record counts them, by its hits. In an {@linkplain #smpLoadout SMP loadout}
 * the spear has to be the main weapon and the mace needs half of the damage;</li>
 * <li>an unused crystal kit;</li>
 * <li>an SMP loadout;</li>
 * <li>an axe and a shield;</li>
 * <li>a sword.</li>
 * </ol>
 * Reads only what the oldest records have too, so a fight gets the same kit when it ends and when an old profile is
 * backfilled; never the telemetry fields.
 *
 * <p>Kits are stored in the profile samples. Changing a rule needs another {@code PlayerProfile.SCHEMA_VERSION} and a
 * backfill that reclassifies every sample, which {@code StorageManager.backfillKits} does.
 */
public final class KitClassifier {
    /** Share of the damage from which a special weapon decides on its own. */
    static final double DOMINANT_SHARE = 0.50;
    /** Share from which it decides unless it hit exactly once; also the share of all hits that shows real use. */
    static final double SPECIAL_SHARE = 0.35;
    /** With many hits, this share of the damage is enough: light jabs or blasts next to a few heavy sword hits. */
    static final double MIN_USE_SHARE = 0.20;
    static final int MIN_USES = 3;
    /** Below this much damage dealt, what was carried tells more than what was hit with. */
    static final double MIN_DAMAGE = 4;
    /** Kinds of supplies that make an SMP loadout by themselves, and the number that does once one of them is used. */
    static final int SMP_CARRIED = 3;
    static final int SMP_WITH_ONE_USED = 2;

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
        List<ItemInfo> gear = p.gear == null ? List.of() : p.gear;
        boolean smp = smpLoadout(gear, p.consumables);
        CombatKit special = specialWeapon(p, smp);
        if (special != null) return special;

        if (p.damageDealt < MIN_DAMAGE && carries(gear, "minecraft:end_crystal")
                && (carries(gear, "minecraft:obsidian") || carries(gear, "minecraft:respawn_anchor"))) {
            return CombatKit.CRYSTAL;
        }
        if (smp) return CombatKit.SMP;

        boolean axe = Boolean.TRUE.equals(p.axeInKit) || carries(gear, WeaponKind.AXE);
        boolean sword = carries(gear, WeaponKind.SWORD);
        boolean shield = Boolean.TRUE.equals(p.shieldInKit) || carries(gear, "minecraft:shield")
                || p.shieldsDisabled > 0;
        if (axe && (shield || !sword)) return CombatKit.AXE_SHIELD;
        return sword ? CombatKit.SWORD : null;
    }

    /** Of the special weapons that qualify, the one with the most damage; ties go in the order of the tabs. */
    private static CombatKit specialWeapon(FightRecord.Participant p, boolean smp) {
        // Anchors are explosives too; TNT minecarts are, but say nothing about crystals
        // Shares have three decimals: rounding the difference keeps it comparable
        double crystal = StyleCalculator.round(Math.max(0, share(p, "explosives") - share(p, "cart")));
        double mace = share(p, "mace");
        double spear = share(p, "spear");
        int blasts = count(p, "crystal_burst") + count(p, "anchor_burst");
        int allHits = p.meleeHits + p.rangedHits + blasts + count(p, "cart_burst");

        CombatKit kit = null;
        double largest = 0;
        if (usedEnough(crystal, blasts, allHits)) {
            kit = CombatKit.CRYSTAL;
            largest = crystal;
        }
        // Records do not count mace hits, and technique counts would not do: one smash can make several
        if (mace >= (smp ? DOMINANT_SHARE : SPECIAL_SHARE) && mace > largest) {
            kit = CombatKit.MACE;
            largest = mace;
        }
        boolean spearFight = smp ? mainWeapon(spear, p.spearHits, allHits) : usedEnough(spear, p.spearHits, allHits);
        if (spearFight && spear > largest) kit = CombatKit.SPEAR;
        return kit;
    }

    /** A hit count of 0 with damage comes from a record that did not count them yet. */
    private static boolean usedEnough(double share, int hits, int allHits) {
        return share >= DOMINANT_SHARE
                || share >= SPECIAL_SHARE && hits != 1
                || share >= MIN_USE_SHARE && hits >= MIN_USES && hits >= SPECIAL_SHARE * allHits;
    }

    /** SMP is played with and without a spear: next to a sword or an axe it keeps the fight SMP. */
    private static boolean mainWeapon(double share, int hits, int allHits) {
        return share >= DOMINANT_SHARE
                || share >= SPECIAL_SHARE && (hits == 0 || hits >= MIN_USES && hits >= DOMINANT_SHARE * allHits);
    }

    /** Hits of one technique; 0 when the record has none. */
    private static int count(FightRecord.Participant p, String technique) {
        return p.techniques == null ? 0 : p.techniques.getOrDefault(technique, 0);
    }

    /** Share of the player's own damage; 0 in records from before it was measured. */
    private static double share(FightRecord.Participant p, String style) {
        return p.fightStyle == null ? 0 : p.fightStyle.getOrDefault(style, 0.0);
    }

    /**
     * Several kinds of supplies, carried at the start or used. Two kinds nobody touched are not enough: a sword duel
     * with totems and pearls left in the inventory stays a sword duel.
     */
    private static boolean smpLoadout(List<ItemInfo> gear, Map<String, Integer> consumables) {
        Set<String> groups = new HashSet<>();
        for (ItemInfo item : gear) {
            if (item.id() != null && SUPPLIES.containsKey(item.id())) groups.add(SUPPLIES.get(item.id()));
        }
        boolean used = false;
        if (consumables != null) {
            for (String id : consumables.keySet()) {
                if (!SUPPLIES.containsKey(id)) continue;
                groups.add(SUPPLIES.get(id));
                used = true;
            }
        }
        return groups.size() >= SMP_CARRIED || used && groups.size() >= SMP_WITH_ONE_USED;
    }

    private static boolean carries(List<ItemInfo> gear, String id) {
        return gear.stream().anyMatch(i -> id.equals(i.id()));
    }

    private static boolean carries(List<ItemInfo> gear, WeaponKind kind) {
        return gear.stream().anyMatch(i -> i.id() != null && i.weaponKind() == kind);
    }
}
