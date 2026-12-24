package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.storage.StorageManager;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static dev.pvpanalysis.core.model.CombatKit.AXE_SHIELD;
import static dev.pvpanalysis.core.model.CombatKit.CRYSTAL;
import static dev.pvpanalysis.core.model.CombatKit.MACE;
import static dev.pvpanalysis.core.model.CombatKit.SMP;
import static dev.pvpanalysis.core.model.CombatKit.SPEAR;
import static dev.pvpanalysis.core.model.CombatKit.SWORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class KitClassifierTest {
    /** A fighter who dealt 20 damage and carried these items. */
    private static FightRecord.Participant fighter(String... items) {
        FightRecord.Participant p = new FightRecord.Participant();
        p.damageDealt = 20;
        p.shieldInKit = false;
        p.axeInKit = false;
        List<ItemInfo> gear = new ArrayList<>();
        for (String id : items) gear.add(ItemInfo.of("minecraft:" + id, 1));
        p.gear = gear;
        return p;
    }

    private static FightRecord.Participant shares(FightRecord.Participant p, Object... keysAndShares) {
        for (int i = 0; i < keysAndShares.length; i += 2) {
            p.fightStyle.put((String) keysAndShares[i], (Double) keysAndShares[i + 1]);
        }
        return p;
    }

    /** An SMP loadout without a spear: three kinds of supplies. */
    private static FightRecord.Participant smp() {
        return fighter("netherite_sword", "totem_of_undying", "golden_apple", "ender_pearl");
    }

    private static FightRecord.Participant using(FightRecord.Participant p, String item, int count) {
        p.consumables.put("minecraft:" + item, count);
        return p;
    }

    private static FightRecord.Participant melee(FightRecord.Participant p, int hits) {
        p.meleeHits = hits;
        return p;
    }

    /** Spear hits are among the melee hits, as the session counts them. */
    private static FightRecord.Participant spear(FightRecord.Participant p, int hits, double share) {
        p.spearHits = hits;
        return shares(p, "spear", share);
    }

    private static FightRecord.Participant blasts(FightRecord.Participant p, int crystals, int anchors,
                                                  double share) {
        if (crystals > 0) p.techniques.put("crystal_burst", crystals);
        if (anchors > 0) p.techniques.put("anchor_burst", anchors);
        return shares(p, "explosives", share);
    }

    private static CombatKit kit(FightRecord.Participant p) {
        return KitClassifier.classify(p);
    }

    @Test
    void keysAreStable() {
        assertEquals(List.of("crystal", "mace", "spear", "smp", "axe_shield", "sword"),
                Arrays.stream(CombatKit.values()).map(k -> k.key).toList());
        for (CombatKit k : CombatKit.values()) {
            assertEquals(k, CombatKit.byKey(k.key));
            assertEquals("\"" + k.key + "\"", StorageManager.GSON.toJson(k), "the JSON name is the key");
        }
        assertNull(CombatKit.byKey("overall"), "a tab, never the kit of a fight");
        assertNull(CombatKit.byKey("SWORD"));
        assertNull(CombatKit.byKey(null));
    }

    @Test
    void specialDamageDecidesFromItsShare() {
        assertEquals(CRYSTAL, kit(shares(fighter("netherite_sword"), "explosives", 0.35)));
        assertEquals(SWORD, kit(shares(fighter("netherite_sword"), "explosives", 0.349)));
        assertEquals(MACE, kit(shares(fighter("netherite_sword"), "mace", 0.35)));
        assertEquals(SWORD, kit(shares(fighter("netherite_sword"), "mace", 0.349)));
        assertEquals(SPEAR, kit(shares(fighter("netherite_sword"), "spear", 0.35)));
        assertEquals(SWORD, kit(shares(fighter("netherite_sword"), "spear", 0.349)));
    }

    @Test
    void largestSpecialShareWins() {
        assertEquals(MACE, kit(shares(fighter(), "explosives", 0.4, "mace", 0.5)));
        assertEquals(SPEAR, kit(shares(fighter(), "mace", 0.4, "spear", 0.41)));
        assertEquals(CRYSTAL, kit(shares(fighter(), "explosives", 0.45, "mace", 0.2, "spear", 0.35)));
    }

    @Test
    void tiesGoInEnumOrder() {
        assertEquals(CRYSTAL, kit(shares(fighter(), "explosives", 0.5, "mace", 0.5)));
        assertEquals(CRYSTAL, kit(shares(fighter(), "explosives", 0.5, "spear", 0.5)));
        assertEquals(MACE, kit(shares(fighter(), "mace", 0.5, "spear", 0.5)));
        assertEquals(CRYSTAL, kit(shares(fighter(), "explosives", 0.95, "cart", 0.6, "mace", 0.35)));
    }

    @Test
    void cartDamageIsNotCrystal() {
        assertEquals(SWORD, kit(shares(fighter("diamond_sword"), "explosives", 0.9, "cart", 0.9)));
        assertEquals(SWORD, kit(shares(fighter("diamond_sword"), "explosives", 0.9, "cart", 0.56)));
        // 0.95 - 0.6 is a little less than 0.35 in binary
        assertEquals(CRYSTAL, kit(shares(fighter("diamond_sword"), "explosives", 0.95, "cart", 0.6)));
        assertEquals(SWORD, kit(shares(fighter("diamond_sword"), "explosives", 0.1, "cart", 0.9)), "never negative");
    }

    @Test
    void carriedButUnusedMaceOrSpearNeverDecides() {
        assertEquals(SWORD, kit(fighter("netherite_sword", "mace", "iron_spear", "trident")));
        assertNull(kit(fighter("mace")));
        assertNull(kit(fighter("iron_spear")));
    }

    @Test
    void crystalPlayerWhoNeverGotToDealDamage() {
        FightRecord.Participant p = fighter("netherite_sword", "end_crystal", "obsidian", "totem_of_undying",
                "golden_apple");
        p.damageDealt = 3.99;
        assertEquals(CRYSTAL, kit(p));
        p.damageDealt = 4;
        assertEquals(SWORD, kit(p), "with damage, the damage decides, and nobody touched the two supplies");

        FightRecord.Participant anchors = fighter("end_crystal", "respawn_anchor");
        anchors.damageDealt = 0;
        assertEquals(CRYSTAL, kit(anchors));
        FightRecord.Participant alone = fighter("netherite_sword", "end_crystal");
        alone.damageDealt = 0;
        assertEquals(SWORD, kit(alone), "nothing to place the crystal on");
        FightRecord.Participant noCrystal = fighter("netherite_sword", "obsidian", "respawn_anchor");
        noCrystal.damageDealt = 0;
        assertEquals(SWORD, kit(noCrystal));
    }

    @Test
    void smpNeedsThreeCarriedSuppliesOrTwoWithOneUsed() {
        assertEquals(SMP, kit(fighter("netherite_sword", "totem_of_undying", "ender_pearl", "cobweb")));
        assertEquals(SWORD, kit(fighter("netherite_sword", "totem_of_undying", "ender_pearl")),
                "two kinds nobody touched");
        assertEquals(AXE_SHIELD, kit(fighter("netherite_axe", "shield", "totem_of_undying", "ender_pearl")));
        assertEquals(SMP, kit(using(fighter("netherite_sword", "totem_of_undying", "ender_pearl"),
                "ender_pearl", 1)));
        assertEquals(SWORD, kit(using(fighter("netherite_sword", "totem_of_undying", "totem_of_undying"),
                "totem_of_undying", 9)), "one kind, however much of it");
        assertEquals(SWORD, kit(using(fighter("netherite_sword", "golden_apple", "enchanted_golden_apple"),
                "golden_apple", 5)), "both apples are one group");
        assertEquals(SWORD, kit(using(fighter("netherite_sword", "potion", "splash_potion", "lingering_potion"),
                "splash_potion", 5)), "and so are the potions");
        assertEquals(SMP, kit(using(fighter("experience_bottle", "wind_charge"), "wind_charge", 1)));
        assertEquals(SMP, kit(using(fighter("cobweb", "splash_potion"), "cobweb", 1)));
        assertEquals(SWORD, kit(using(fighter("netherite_sword", "totem_of_undying", "ender_pearl"),
                "arrow", 3)), "using something else is no use of a supply");
    }

    @Test
    void spearByUse() {
        // Many light jabs next to a few heavy sword hits
        assertEquals(SPEAR, kit(spear(melee(fighter("netherite_sword"), 8), 3, 0.20)));
        assertEquals(SWORD, kit(spear(melee(fighter("netherite_sword"), 8), 2, 0.20)), "two hits");
        assertEquals(SWORD, kit(spear(melee(fighter("netherite_sword"), 9), 3, 0.20)), "a third of the hits");
        assertEquals(SWORD, kit(spear(melee(fighter("netherite_sword"), 8), 3, 0.199)), "too little damage");
    }

    @Test
    void spearInAnSmpFightHasToBeTheMainWeapon() {
        assertEquals(SPEAR, kit(spear(melee(smp(), 8), 4, 0.35)), "half of the hits");
        assertEquals(SMP, kit(spear(melee(smp(), 8), 3, 0.40)));
        assertEquals(SMP, kit(spear(melee(smp(), 8), 4, 0.349)));
        assertEquals(SMP, kit(spear(melee(smp(), 8), 3, 0.20)));
        assertEquals(SPEAR, kit(spear(melee(smp(), 20), 1, 0.50)), "half of the damage");
        assertEquals(SMP, kit(spear(melee(smp(), 4), 2, 0.40)), "half of the hits, but only two");
        assertEquals(SMP, kit(melee(smp(), 8)), "the same loadout without a spear");
    }

    @Test
    void crystalsByUseWithOrWithoutSupplies() {
        for (FightRecord.Participant p : List.of(fighter("netherite_sword"), smp())) {
            assertEquals(CRYSTAL, kit(blasts(melee(p, 5), 2, 1, 0.20)), "3 of 8 hits");
        }
        assertEquals(SMP, kit(blasts(melee(smp(), 6), 2, 0, 0.20)), "two blasts");
        assertEquals(SMP, kit(blasts(melee(smp(), 6), 2, 1, 0.20)), "3 of 9 hits");
        assertEquals(SMP, kit(blasts(melee(smp(), 5), 2, 1, 0.199)));
        assertEquals(CRYSTAL, kit(blasts(melee(smp(), 8), 2, 0, 0.35)), "two blasts are no accident");
    }

    @Test
    void cartBurstsAreHitsButNotCrystalHits() {
        FightRecord.Participant p = blasts(melee(smp(), 5), 3, 0, 0.20);
        p.techniques.put("cart_burst", 1);
        assertEquals(SMP, kit(p), "3 of 9");
        FightRecord.Participant carts = blasts(melee(smp(), 5), 0, 0, 0.20);
        carts.techniques.put("cart_burst", 5);
        assertEquals(SMP, kit(carts));
        FightRecord.Participant bow = spear(melee(fighter("netherite_sword"), 6), 3, 0.20);
        bow.rangedHits = 3;
        assertEquals(SWORD, kit(bow), "arrows count among all hits too");
    }

    @Test
    void exactlyOneHitIsAnAccident() {
        for (FightRecord.Participant p : List.of(fighter("netherite_sword"), smp())) {
            assertEquals(p.gear.size() > 1 ? SMP : SWORD, kit(spear(p, 1, 0.49)));
            assertEquals(SPEAR, kit(spear(p, 1, 0.50)));
        }
        assertEquals(SWORD, kit(blasts(fighter("netherite_sword"), 1, 0, 0.49)));
        assertEquals(CRYSTAL, kit(blasts(fighter("netherite_sword"), 0, 1, 0.50)));
    }

    @Test
    void anOldRecordWithoutTheHitCountPasses() {
        for (FightRecord.Participant p : List.of(fighter("netherite_sword"), smp())) {
            p.meleeHits = 10;
            assertEquals(SPEAR, kit(spear(p, 0, 0.35)));
            p.fightStyle.clear();
            assertEquals(CRYSTAL, kit(blasts(p, 0, 0, 0.35)));
        }
    }

    @Test
    void aMaceInAnSmpFightNeedsHalfTheDamage() {
        assertEquals(MACE, kit(shares(fighter("netherite_sword"), "mace", 0.35)));
        assertEquals(SMP, kit(shares(smp(), "mace", 0.49)));
        assertEquals(MACE, kit(shares(smp(), "mace", 0.50)));
        FightRecord.Participant p = shares(smp(), "mace", 0.40);
        p.techniques.put("stun_slam", 4);
        p.techniques.put("wind_charge_mace", 4);
        p.techniques.put("breach_swap", 4);
        assertEquals(SMP, kit(p), "one smash can make several techniques");
    }

    @Test
    void anUnqualifiedMaceDoesNotHideASpear() {
        assertEquals(SPEAR, kit(shares(spear(melee(smp(), 8), 4, 0.35), "mace", 0.45)));
    }

    @Test
    void usedSuppliesAndHitCountsMayBeMissing() {
        FightRecord.Participant p = shares(fighter("netherite_sword", "totem_of_undying", "ender_pearl"),
                "spear", 0.35);
        p.techniques = null;
        p.consumables = null;
        assertEquals(SPEAR, kit(p));
        p.gear = null;
        assertEquals(SPEAR, kit(p));
        p.fightStyle = null;
        assertNull(kit(p));
    }

    @Test
    void usedSuppliesCountLikeCarriedOnes() {
        FightRecord.Participant p = fighter("netherite_axe", "shield", "golden_apple");
        assertEquals(AXE_SHIELD, kit(p));
        p.consumables.put("minecraft:golden_apple", 2);
        assertEquals(AXE_SHIELD, kit(p), "the same group twice");
        p.consumables.put("minecraft:ender_pearl", 1);
        assertEquals(SMP, kit(p));
    }

    @Test
    void axeAndShield() {
        assertEquals(AXE_SHIELD, kit(fighter("netherite_sword", "netherite_axe", "shield")));
        assertEquals(AXE_SHIELD, kit(fighter("netherite_axe")), "an axe and no sword");
        assertEquals(SWORD, kit(fighter("netherite_sword", "netherite_axe")), "no shield seen");
        assertEquals(SWORD, kit(fighter("netherite_sword", "netherite_pickaxe", "shield")), "a pickaxe is no axe");

        FightRecord.Participant later = fighter("netherite_sword"); // picked up during the fight
        later.axeInKit = true;
        assertEquals(SWORD, kit(later));
        later.shieldInKit = true;
        assertEquals(AXE_SHIELD, kit(later));

        FightRecord.Participant breaker = fighter("netherite_sword", "netherite_axe");
        breaker.shieldsDisabled = 1;
        assertEquals(AXE_SHIELD, kit(breaker));
    }

    @Test
    void swordAndNothing() {
        assertEquals(SWORD, kit(fighter("wooden_sword", "shield")));
        assertNull(kit(fighter()));
        assertNull(kit(fighter("bow")));
    }

    @Test
    void oldRecordWithoutTheNewerFields() {
        FightRecord.Participant p = StorageManager.GSON.fromJson("""
                {"uuid": "00000000-0000-0000-0000-000000000001", "damage_dealt": 18.0,
                 "fight_style": {"mace": 0.0, "explosives": 0.4},
                 "gear": [{"id": "minecraft:netherite_sword", "count": 1}]}""", FightRecord.Participant.class);
        assertNull(p.shieldInKit);
        assertNull(p.axeInKit);
        assertEquals(CRYSTAL, kit(p), "no cart key: all of it was crystals and anchors");
        p.fightStyle = new TreeMap<>(Map.of("explosives", 0.1));
        assertEquals(SWORD, kit(p));
        p.fightStyle = null;
        p.consumables = null;
        assertEquals(SWORD, kit(p));
        p.gear = List.of(ItemInfo.of(null, 1));
        assertNull(kit(p), "an item without an id");
        p.gear = null;
        assertNull(kit(p));
    }

    @Test
    void bothPlayersOfAFightAreJudgedOnTheirOwn() {
        FightRecord f = new FightRecord();
        f.participants.add(shares(fighter("mace", "netherite_sword"), "mace", 0.8));
        f.participants.add(fighter("netherite_sword"));
        assertEquals(List.of(MACE, SWORD), f.participants.stream().map(KitClassifier::classify).toList());
    }
}
