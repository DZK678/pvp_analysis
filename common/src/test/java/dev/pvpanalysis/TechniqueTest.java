package dev.pvpanalysis;

import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.WeaponKind;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.AXE;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.BREACH_MACE;
import static dev.pvpanalysis.Arena.MACE;
import static dev.pvpanalysis.Arena.SWORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TechniqueTest {
    private final Arena arena = new Arena().run(1);

    private Map<String, Integer> finish() {
        arena.run(502);
        return arena.last(A).techniques;
    }

    private void mace(double fall) {
        arena.hit(A, B, 5, DamageKind.MELEE, MACE, fall);
    }

    @Test
    void breachSwapBeforeAndAfterHitCountsOnce() {
        arena.hit(B, A, 1).run(5);
        arena.sessions.onSlotSwap(A, SWORD, BREACH_MACE);
        arena.run(2).hit(A, B, 5, DamageKind.MELEE, BREACH_MACE, 0).run(1);
        arena.sessions.onSlotSwap(A, BREACH_MACE, SWORD);
        assertEquals(Map.of("breach_swap", 1), finish());
    }

    @Test
    void breachSwapRightAfterMaceHit() {
        arena.hit(A, B, 5, DamageKind.MELEE, BREACH_MACE, 0).run(1);
        arena.sessions.onSlotSwap(A, BREACH_MACE, SWORD);
        assertEquals(Map.of("breach_swap", 1), finish());
    }

    @Test
    void breachSwapNeedsAMaceHit() {
        arena.hit(A, B, 5).run(1);
        arena.sessions.onSlotSwap(A, SWORD, BREACH_MACE); // the sword did the damage
        arena.run(20);
        arena.sessions.onSlotSwap(A, BREACH_MACE, SWORD); // passing over the mace on the way to the sword
        arena.run(1).hit(A, B, 5);
        assertEquals(Map.of(), finish());
    }

    @Test
    void slowSwapOrPlainMaceIsNotBreachSwap() {
        arena.sessions.onSlotSwap(A, SWORD, BREACH_MACE);
        arena.run(4).hit(A, B, 5, DamageKind.MELEE, BREACH_MACE, 0).run(20);
        arena.sessions.onSlotSwap(A, SWORD, MACE);
        arena.hit(A, B, 5, DamageKind.MELEE, MACE, 0);
        assertEquals(Map.of(), finish());
    }

    @Test
    void stunSlamAsFightOpener() {
        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
        arena.run(12);
        mace(3);
        assertEquals(Map.of("stun_slam", 1), finish());
        assertEquals(1, arena.last(A).shieldsDisabled, "opening shield break is credited");
    }

    @Test
    void stunSlamNeedsFallAndWindow() {
        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
        arena.run(5);
        mace(0.5);
        arena.run(26);
        mace(5);
        assertEquals(Map.of(), finish());
    }

    private void fallingCrits(ItemInfo weapon) {
        arena.hit(B, A, 1);
        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
        for (int i = 0; i < 2; i++) {
            arena.run(11).hit(A, B, 8, DamageKind.MELEE, weapon, 3);
            arena.sessions.onCrit(A, B);
        }
    }

    @Test
    void fallingSwordCritsAreNotAStunSlam() {
        fallingCrits(SWORD);
        assertEquals(Map.of("shield_punish", 1), finish());
    }

    @Test
    void fallingAxeCritsAreNotAStunSlam() {
        fallingCrits(AXE);
        assertEquals(Map.of(), finish());
    }

    @Test
    void noMaceTechniqueWithoutAMaceHit() {
        for (ItemInfo weapon : new ItemInfo[]{SWORD, AXE, Arena.SPEAR}) {
            Arena arena = new Arena().run(1);
            arena.sessions.onItemUsed(A, "minecraft:wind_charge");
            arena.sessions.onPearlLanded(A);
            arena.sessions.onGliding(A);
            arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
            arena.spear(A, B, 2, 1, 0).run(2);
            arena.sessions.onSlotSwap(A, weapon, BREACH_MACE);
            arena.sessions.onSlotSwap(A, BREACH_MACE, weapon);
            for (int i = 0; i < 2; i++) {
                arena.hit(A, B, 2, DamageKind.MELEE, weapon, 8);
                arena.sessions.onCrit(A, B);
                arena.run(3);
            }
            arena.sessions.onShieldHit(A, B, false, weapon.weaponKind(), -1, 8);
            arena.run(502);
            var found = new java.util.TreeSet<>(arena.last(A).techniques.keySet());
            found.removeAll(java.util.Set.of("combo", "shield_punish"));
            assertEquals(java.util.Set.of(), found, weapon.id());
            assertEquals(Map.of(), arena.last(B).techniques, weapon.id());
        }
    }

    @Test
    void shieldPunish() {
        arena.hit(A, B, 1).run(2);
        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
        arena.sessions.onSlotSwap(A, AXE, SWORD);
        arena.run(12).hit(A, B, 8);
        arena.sessions.onCrit(A, B);
        assertEquals(1, finish().get("shield_punish"));
    }

    @Test
    void windChargeMace() {
        arena.sessions.onItemUsed(A, "minecraft:wind_charge");
        arena.run(25);
        mace(6);
        arena.run(5);
        arena.sessions.onGrounded(A); // landed between the smashes: no Wind Burst chain
        arena.run(1);
        mace(6);
        assertEquals(Map.of("wind_charge_mace", 1), finish());
    }

    @Test
    void comboResetsWhenHitBack() {
        arena.hit(A, B, 1).hit(A, B, 1).hit(B, A, 1).hit(A, B, 1).hit(A, B, 1).hit(A, B, 1).hit(A, B, 1);
        assertEquals(Map.of("combo", 1), finish());
        assertEquals(4, arena.last(A).maxCombo);
    }

    @Test
    void explosionsAndRangedAccuracy() {
        arena.hit(A, B, 6, DamageKind.CRYSTAL, ItemInfo.EMPTY, 0).hit(A, B, 6, DamageKind.ANCHOR, ItemInfo.EMPTY, 0);
        for (int i = 0; i < 4; i++) {
            arena.run(1);
            arena.sessions.onShot(A);
            arena.sessions.onShot(A); // multishot
        }
        arena.hit(A, B, 3, DamageKind.RANGED, ItemInfo.of("minecraft:bow", 1), 0);
        Map<String, Integer> techniques = finish();
        assertEquals(1, techniques.get("crystal_burst"));
        assertEquals(1, techniques.get("anchor_burst"));
        assertEquals(0.25, arena.last(A).rangedAccuracy, 1e-9);
    }

    @Test
    void styleTags() {
        arena.active(B).hit(A, B, 8, DamageKind.MELEE, MACE, 5).run(70).active(B).hit(A, B, 8, DamageKind.MELEE, MACE, 5);
        finish();
        assertTrue(arena.profiles.get(A).style.tags().contains("mace_specialist"));
        assertEquals(1.0, arena.profiles.get(A).style.coefficients().get("mace"));
        arena.last(A).fightStyle.values().forEach(v -> assertTrue(v >= 0 && v <= 1));
    }
}
