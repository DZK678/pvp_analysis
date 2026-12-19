package dev.pvpanalysis;

import dev.pvpanalysis.core.model.CobwebTrap;
import dev.pvpanalysis.core.model.Meal;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.technique.TechniqueDetector;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static dev.pvpanalysis.Arena.MACE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mace and elytra air play, melee fundamentals, spears and survival IQ. */
class ModernTechniqueTest {
    private final Arena arena = new Arena().run(1);

    private FightRecord.Participant finish(java.util.UUID who) {
        arena.run(502);
        return arena.last(who);
    }

    private void mace(double fall) {
        arena.hit(A, B, 5, DamageKind.MELEE, MACE, fall);
    }

    // ---- Mace & elytra ----

    @Test
    void elytraMaceRightAfterGliding() {
        arena.sessions.onGliding(A);
        arena.run(8);
        mace(5);
        arena.run(2);
        mace(5); // the glide was used up by the first smash
        assertEquals(Map.of("elytra_mace", 1, "wind_burst_chain", 1), finish(A).techniques);
    }

    @Test
    void elytraMaceNeedsSmashInsideWindow() {
        arena.sessions.onGliding(A);
        arena.run(5);
        mace(0.5); // no fall: not a smash
        arena.sessions.onGliding(A);
        arena.run(11);
        arena.sessions.onGrounded(A);
        arena.run(1);
        mace(5);
        assertEquals(Map.of(), finish(A).techniques);
    }

    @Test
    void windBurstChainCountsOncePerAirborneSeries() {
        mace(6);
        arena.run(20);
        mace(6);
        arena.run(20);
        mace(6);
        arena.sessions.onGrounded(A);
        arena.run(1);
        mace(6);
        arena.run(15);
        mace(6);
        assertEquals(2, finish(A).techniques.get("wind_burst_chain"));
    }

    @Test
    void windBurstChainBreaksOnLongGap() {
        mace(6);
        arena.run(61);
        mace(6);
        assertNull(finish(A).techniques.get("wind_burst_chain"));
    }

    @Test
    void pearlMace() {
        arena.sessions.onPearlLanded(A);
        arena.run(20);
        mace(0);
        arena.sessions.onPearlLanded(A);
        arena.run(31);
        mace(0);
        assertEquals(Map.of("pearl_mace", 1), finish(A).techniques);
    }

    @Test
    void maceBlockAndParryCountAsDefense() {
        arena.hit(B, A, 1);
        arena.sessions.onShieldHit(A, B, false, WeaponKind.MACE, 6, 5);  // raised just in time, mace smash
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD, 40, 0); // held up for 2 s: passive
        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE, 5, 0);     // disabled: no parry
        FightRecord.Participant b = finish(B);
        assertEquals(Map.of("mace_block", 1, "shield_parry", 1), b.techniques);
        assertEquals(3, b.shieldBlocks);
        assertEquals(1, b.shieldParries);
        assertEquals(0.333, b.shieldParryRate);
    }

    @Test
    void parryWindowLeavesRoomForPing() {
        arena.hit(B, A, 1);
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD, 11, 0);
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD, 12, 0);
        assertEquals(1, finish(B).shieldParries);
    }

    @Test
    void blockJustBeforeFirstDamageBelongsToFight() {
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD, 3, 0);
        arena.run(10).hit(A, B, 5);
        assertEquals(1, finish(B).shieldParries);

        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD, 3, 0);
        arena.run(41).hit(A, B, 5);
        assertEquals(0, finish(B).shieldBlocks, "too old to be part of the fight");
    }

    @Test
    void knockbackIsNotAJump() {
        double jump = 0.42F;
        assertTrue(TechniqueDetector.isJump(0.42, jump));
        assertTrue(TechniqueDetector.isJump(0.62, jump + 0.2), "Jump Boost II");
        assertFalse(TechniqueDetector.isJump(0.3608, jump), "a plain hit");
        assertFalse(TechniqueDetector.isJump(0.4, jump), "the vanilla maximum for hits");
        assertFalse(TechniqueDetector.isJump(0.4, jump + 0.2), "a hit with Jump Boost II");
        assertFalse(TechniqueDetector.isJump(1.1, jump), "thrown up by a wind charge");
    }

    @Test
    void jumpResetOncePerHitInsideWindow() {
        arena.hit(A, B, 4).run(2);
        arena.sessions.onJump(B);
        arena.sessions.onJump(B);
        arena.run(10).hit(A, B, 4).run(5);
        arena.sessions.onJump(B);
        FightRecord.Participant b = finish(B);
        assertEquals(1, b.jumpResets);
        assertEquals(2, b.meleeHitsTaken);
        assertEquals(0.5, b.jumpResetRate);
    }

    @Test
    void jumpRightAfterEachHitIsReset() {
        for (int i = 0; i < 3; i++) {
            arena.hit(A, B, 2);
            arena.sessions.onJump(B);
            arena.run(11);
        }
        assertEquals(3, finish(B).jumpResets);
    }

    @Test
    void attackChargeAveragesMeasuredSwings() {
        arena.swing(A, B, 5, 1.0).run(12).swing(A, B, 5, 1.0).run(3).swing(A, B, 1, 0.4).hit(A, B, 1);
        FightRecord.Participant a = finish(A);
        assertEquals(0.8, a.avgAttackCharge);
        assertNull(arena.last(B).avgAttackCharge, "never swung");
    }

    /** The victim stands in the web for this many ticks, as the per-tick polling reports it. */
    private void stuck(CobwebTrap web, java.util.UUID victim, int ticks) {
        for (int i = 0; i < ticks; i++) {
            arena.sessions.onInCobweb(web, victim);
            arena.run(1);
        }
    }

    @Test
    void cobwebTrapNeedsFightAndRadius() {
        assertNull(arena.sessions.onCobwebPlaced(A, 1.0), "no fight yet");
        arena.hit(A, B, 5);
        assertNull(arena.sessions.onCobwebPlaced(A, 3.0), "too far away");
        stuck(arena.sessions.onCobwebPlaced(A, 2.0), B, 1);
        assertEquals(1, finish(A).techniques.get("cobweb_trap"));
        assertTrue(arena.sessions.activeOpponents(A).isEmpty(), "fight is over");
    }

    @Test
    void cobwebThatCatchesNoOpponentIsNotATrap() {
        arena.hit(A, B, 5);
        for (int i = 0; i < 53; i++) arena.sessions.onCobwebPlaced(A, 1.0);
        CobwebTrap web = arena.sessions.onCobwebPlaced(A, 1.0);
        stuck(web, A, 5); // the owner
        stuck(web, C, 5); // a bystander
        assertEquals(Map.of(), finish(A).techniques);
    }

    @Test
    void longStayAndHitsInOneCobwebAreOneTrap() {
        arena.hit(A, B, 1);
        CobwebTrap web = arena.sessions.onCobwebPlaced(A, 0.5);
        for (int i = 0; i < 20; i++) {
            stuck(web, B, 10);
            arena.hit(A, B, 1);
        }
        assertEquals(1, finish(A).techniques.get("cobweb_trap"));
    }

    @Test
    void cobwebsAddedWhileTheVictimIsStuckAreTheSameTrap() {
        arena.hit(A, B, 1);
        for (int i = 0; i < 53; i++) stuck(arena.sessions.onCobwebPlaced(A, 0.5), B, 4);
        assertEquals(1, finish(A).techniques.get("cobweb_trap"));
    }

    @Test
    void eachCobwebCatchesOnce() {
        arena.hit(A, B, 1);
        CobwebTrap web = arena.sessions.onCobwebPlaced(A, 0.5);
        stuck(web, B, 5);
        arena.run(40);
        stuck(web, B, 5); // walks back into the same web
        arena.run(40);
        stuck(arena.sessions.onCobwebPlaced(A, 0.5), B, 5); // got out and was caught again
        assertEquals(2, finish(A).techniques.get("cobweb_trap"));
    }

    @Test
    void activeOpponentsAreThoseStillFighting() {
        arena.hit(A, B, 5);
        assertEquals(java.util.Set.of(B), arena.sessions.activeOpponents(A));
        assertEquals(java.util.Set.of(), arena.sessions.activeOpponents(C));
    }

    // ---- Spear ----

    @Test
    void spearJabChargeAndMaceCombo() {
        arena.spear(A, B, 4, 3.4, 2);    // far: jab
        arena.run(12).spear(A, B, 4, 1.5, 11); // close but fast: charge
        arena.run(10);
        mace(0);                          // 10 ticks after the spear: combo
        FightRecord.Participant a = finish(A);
        assertEquals(Map.of("spear_jab", 1, "spear_charge", 1, "spear_mace_combo", 1, "combo", 1), a.techniques);
        assertEquals(2, a.spearHits);
        assertEquals(8.0, a.spearDamage);
        assertEquals(0.615, a.fightStyle.get("spear"), "8 of 13 damage");
    }

    @Test
    void raisedSpearIsAChargeAtAnySpeed() {
        // Backports deal charge damage from 4.6 blocks per second, well below spearChargeMinSpeed
        arena.spear(A, B, 4, 3.4, 5, true);
        FightRecord.Participant a = finish(A);
        assertEquals(Map.of("spear_charge", 1), a.techniques, "not a jab, however far");
        assertEquals(1, a.spearHits);
    }

    @Test
    void lungeThatHitsNobodyIsNotCounted() {
        arena.hit(A, B, 5);
        for (int i = 0; i < 23; i++) {
            arena.sessions.onSpearLunge(A);
            arena.run(21);
        }
        arena.spear(A, B, 4, 2, 0); // long after the last one
        assertEquals(Map.of(), finish(A).techniques);
    }

    @Test
    void lungeNeedsASpearHit() {
        arena.sessions.onSpearLunge(A);
        arena.run(5).hit(A, B, 5); // a sword
        arena.run(30).spear(A, B, 4, 2, 0); // a spear, but no lunge around
        assertEquals(Map.of(), finish(A).techniques);
    }

    @Test
    void lungeCountsOncePerHitInEitherOrder() {
        arena.sessions.onSpearLunge(A); // closes in ...
        arena.run(10).spear(A, B, 4, 2, 0); // ... and hits: one
        arena.sessions.onSpearLunge(A); // the push of that same jab
        arena.run(30).spear(A, B, 4, 2, 0).spear(A, C, 4, 2, 0); // one jab through two players
        arena.sessions.onSpearLunge(A); // pushed after the damage: two
        arena.run(5).spear(A, B, 1, 2, 0); // nothing left to count
        assertEquals(2, finish(A).techniques.get("spear_lunge"));
    }

    @Test
    void lungeIsToldFromASprintJump() {
        assertFalse(TechniqueDetector.isLunge(0.2), "sprint jump");
        assertTrue(TechniqueDetector.isLunge(0.458), "Lunge I");
        assertTrue(TechniqueDetector.isLunge(1.374 * Math.cos(Math.toRadians(60))), "Lunge III, looking down");
    }

    @Test
    void spearMaceComboNeedsSameTargetAndWindow() {
        arena.spear(A, B, 4, 2, 0).hit(A, C, 4, DamageKind.MELEE, MACE, 0);
        arena.run(12).spear(A, B, 4, 2, 0).run(31).hit(A, B, 4, DamageKind.MELEE, MACE, 0);
        assertNull(finish(A).techniques.get("spear_mace_combo"));
    }

    @Test
    void spearPatternsCoverVanillaAndBackports() {
        var p = arena.config.spearItemPatterns;
        assertTrue(dev.pvpanalysis.core.technique.SpearMatcher.matches("minecraft:netherite_spear", p));
        assertTrue(dev.pvpanalysis.core.technique.SpearMatcher.matches("spearmod:spear", p));
        assertTrue(dev.pvpanalysis.core.technique.SpearMatcher.matches("backport:copper_spear", p));
        assertTrue(!dev.pvpanalysis.core.technique.SpearMatcher.matches("minecraft:trident", p));
        assertTrue(!dev.pvpanalysis.core.technique.SpearMatcher.matches("minecraft:spear_head", p));
        assertTrue(dev.pvpanalysis.core.technique.SpearMatcher.matches("weapons:lance",
                java.util.List.of("weapons:lance", "x:*")));
    }

    // ---- Combat IQ & survival ----

    @Test
    void retotemSpeedIsAveragedPerFight() {
        arena.active(B).hit(A, B, 5).hit(B, A, 5);
        arena.sessions.onTotemEquipped(B); // nothing popped yet
        arena.sessions.onTotemPop(B, A, true);
        arena.run(6);
        arena.sessions.onTotemEquipped(B);
        arena.run(5).hit(A, B, 5);
        arena.sessions.onTotemPop(B, A, true);
        arena.run(10);
        arena.sessions.onTotemEquipped(B);
        arena.run(60).hit(A, B, 2); // long enough to be a valid fight
        FightRecord.Participant b = finish(B);
        assertTrue(b.skillCounted);
        assertEquals(2, b.retotems);
        assertEquals(8.0, b.avgRetotemTicks);
        assertEquals(8.0, arena.profiles.get(B).avgRetotemTicks);
        assertNull(arena.last(A).avgRetotemTicks);
    }

    @Test
    void lateTotemIsNotARetotem() {
        arena.hit(A, B, 5);
        arena.sessions.onTotemPop(B, A, true);
        arena.run(61); // just past the window
        arena.sessions.onTotemEquipped(B);
        assertEquals(0, finish(B).retotems);
    }

    @Test
    void healEfficiencyCountsWasteAndHealingTheEnemy() {
        arena.sessions.onHeal(A, 1.0); // outside a fight: ignored
        arena.hit(A, B, 5).hit(B, A, 5);
        arena.sessions.onHeal(A, 0.95);
        arena.sessions.onHeal(A, 0.4);
        arena.sessions.onHealedOther(A, B);
        arena.sessions.onHealedOther(A, C); // not in this fight
        FightRecord.Participant a = finish(A);
        assertEquals(2, a.healsUsed);
        assertEquals(1, a.wastedHeals);
        assertEquals(1, a.enemyHeals);
        assertEquals(0.333, a.healEfficiency);
        assertEquals(0.333, a.fightStyle.get("heal_efficiency"));
    }

    /** A golden apple: 4 food, 9.6 saturation, 4 absorption. */
    private static Meal gapple(double health, double absorption, int food, double saturation) {
        return new Meal(health, absorption, food, saturation, 4, 4, 9.6);
    }

    @Test
    void goldenAppleAtFullHealthIsUsefulWhileItGivesSomething() {
        assertFalse(gapple(1, 0, 20, 20).isWasted(0.85), "pre-gap: new absorption");
        assertFalse(gapple(1, 2, 20, 20).isWasted(0.85), "half of the absorption is gone");
        assertFalse(gapple(1, 4, 20, 5).isWasted(0.85), "low saturation");
        assertFalse(gapple(0.5, 4, 20, 20).isWasted(0.85), "hurt");
        assertTrue(gapple(1, 4, 20, 20).isWasted(0.85), "everything is full");
        assertTrue(gapple(1, 3.5, 20, 18).isWasted(0.85), "everything is almost full");
        assertTrue(gapple(1, 16, 20, 20).isWasted(0.85), "absorption of an enchanted apple is not added to");
    }

    @Test
    void saturationGainIsCappedByTheFoodLevel() {
        assertEquals(9.6, gapple(1, 0, 20, 5).saturationGain(), 1e-9);
        assertEquals(2, gapple(1, 0, 20, 18).saturationGain(), 1e-9);
        assertEquals(4, gapple(1, 0, 10, 10).saturationGain(), 1e-9, "food 14 caps saturation at 14");
    }

    @Test
    void onlyOverhealingLowersHealEfficiency() {
        arena.hit(A, B, 5).hit(B, A, 5);
        arena.sessions.onMeal(A, gapple(1, 0, 20, 20)); // pre-gap
        arena.sessions.onMeal(A, gapple(1, 4, 20, 8));  // saturation
        arena.sessions.onMeal(A, gapple(1, 4, 20, 20)); // nothing left to gain
        arena.sessions.onHeal(A, 1);                    // instant health gives neither
        FightRecord.Participant a = finish(A);
        assertEquals(4, a.healsUsed);
        assertEquals(2, a.wastedHeals);
        assertEquals(0.5, a.healEfficiency);
    }

    @Test
    void healingAnAllyIsNotAnEnemyHeal() {
        arena.hit(A, C, 5).hit(B, C, 5);
        arena.sessions.onHealedOther(A, B);
        assertEquals(0, finish(A).enemyHeals);
    }

    @Test
    void cartBurstIsAnExplosion() {
        arena.hit(A, B, 6, DamageKind.CART, ItemInfo.EMPTY, 0).hit(A, B, 3, DamageKind.CRYSTAL, ItemInfo.EMPTY, 0);
        FightRecord.Participant a = finish(A);
        assertEquals(Map.of("cart_burst", 1, "crystal_burst", 1), a.techniques);
        assertEquals(6.0, a.cartDamage);
        assertEquals(1.0, a.fightStyle.get("explosives"));
        assertEquals(0.667, a.fightStyle.get("cart"));
    }
}
