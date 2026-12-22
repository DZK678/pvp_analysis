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
        assertEquals(SMP, kit(p), "with damage, the damage decides");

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
    void smpNeedsTwoDifferentSupplies() {
        assertEquals(SMP, kit(fighter("netherite_sword", "totem_of_undying", "ender_pearl")));
        assertEquals(SWORD, kit(fighter("netherite_sword", "totem_of_undying", "totem_of_undying")));
        assertEquals(SWORD, kit(fighter("netherite_sword", "golden_apple", "enchanted_golden_apple")),
                "both apples are one group");
        assertEquals(SWORD, kit(fighter("netherite_sword", "potion", "splash_potion", "lingering_potion")),
                "and so are the potions");
        assertEquals(SMP, kit(fighter("experience_bottle", "wind_charge")));
        assertEquals(SMP, kit(fighter("cobweb", "splash_potion")));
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
