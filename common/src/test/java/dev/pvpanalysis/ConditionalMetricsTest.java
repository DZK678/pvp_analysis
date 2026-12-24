package dev.pvpanalysis;

import com.google.gson.JsonObject;
import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.export.DossierBuilder;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DebuffThrow;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.technique.Technique;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Metrics that depend on the kit, the re-totem scenarios and thrown debuffs. */
class ConditionalMetricsTest {
    private static final ItemInfo SHIELD = ItemInfo.of("minecraft:shield", 1);
    private final PvpConfig c = new PvpConfig();
    private final Arena arena = new Arena().run(1);

    /** Perfect crits and no combos: style 0.75. */
    private static ParticipantState critFighter() {
        ParticipantState p = new ParticipantState(UUID.randomUUID(), new PlayerSnapshot("p", List.of()));
        p.meleeHits = 10;
        p.crits = 6;
        return p;
    }

    private ParticipantState fighter(UUID id) {
        return arena.sessions.sessions().iterator().next().participant(id);
    }

    // ---- Kit ----

    @Test
    void kitIsSeenAtTheStartAndDuringTheFight() {
        arena.gear.put(A, List.of(SHIELD));
        arena.sessions.onKit(B, true, true); // not fighting yet
        arena.hit(A, B, 1);
        assertTrue(fighter(A).shieldInKit);
        assertFalse(fighter(A).axeInKit || fighter(B).shieldInKit || fighter(B).axeInKit);
        arena.sessions.onKit(A, false, true);
        arena.sessions.onKit(A, false, false);
        assertTrue(fighter(A).axeInKit && fighter(A).shieldInKit, "once seen, it counts for the whole fight");
        arena.hit(A, B, 10).run(502);
        assertEquals(true, arena.last(A).axeInKit);
        assertEquals(false, arena.last(B).shieldInKit);
    }

    @Test
    void parriesAreNotJudgedWithoutBlocks() {
        ParticipantState p = critFighter();
        p.meleeHitsTaken = 10;
        p.techniques.put(Technique.JUMP_RESET, 4);
        assertEquals(1, SkillCalculator.defense(p), 1e-9, "no shield: jump-resets alone");
        p.shieldInKit = true;
        assertEquals(1, SkillCalculator.defense(p), 1e-9, "a shield left in the hotbar costs nothing");
        p.shieldBlocks = 2;
        assertEquals(0.8, SkillCalculator.defense(p), 1e-9, "plain blocks are worth 0.6");
    }

    @Test
    void shieldPlayNeedsAnAxe() {
        ParticipantState p = critFighter();
        p.hitsBlocked = 3;
        assertNull(SkillCalculator.shieldPlay(p));
        assertEquals(0.75, SkillCalculator.mechanics(p), 1e-9, "its weight goes to the rest");
        p.axeInKit = true;
        assertEquals(0, SkillCalculator.shieldPlay(p), 1e-9);
        assertEquals(0.75 * 0.5 / 0.7, SkillCalculator.mechanics(p), 1e-9);
        p.axeInKit = false;
        p.shieldsDisabled = 1;
        assertEquals(0.25, SkillCalculator.shieldPlay(p), 1e-9, "broken with something else");
    }

    // ---- Techniques ----

    @Test
    void plainFightsLoseNothingForMissingTechniques() {
        ParticipantState p = critFighter();
        assertEquals(0.75, SkillCalculator.mechanics(p), 1e-9);
        p.techniques.put(Technique.COBWEB_TRAP, 1);
        assertEquals(0.75, SkillCalculator.mechanics(p), 1e-9, "a small technique never hurts");
        p.techniques.put(Technique.SHIELD_PUNISH, 4);
        assertEquals((0.75 * 0.5 + 0.3) / 0.8, SkillCalculator.mechanics(p), 1e-9, "many raise the score");
    }

    @Test
    void maceAndSpearCountFromTheSecondHit() {
        arena.gear.put(A, List.of(Arena.SWORD, Arena.MACE, Arena.SPEAR));
        arena.active(A, B).hit(A, B, 2);
        arena.sessions.onCrit(A, B);
        double carried = SkillCalculator.mechanics(fighter(A));
        assertEquals(0.75, carried, 1e-9, "only carried");
        arena.hit(A, B, 2, DamageKind.MELEE, Arena.MACE, 0);
        arena.sessions.onCrit(A, B);
        assertEquals(carried, SkillCalculator.mechanics(fighter(A)), 1e-9, "one hit may be a misclick");
        arena.hit(A, B, 2, DamageKind.MELEE, Arena.MACE, 0);
        arena.sessions.onCrit(A, B);
        assertTrue(SkillCalculator.mechanics(fighter(A)) < carried, "used without any technique");

        ParticipantState spear = critFighter();
        spear.spearHits = 1;
        assertEquals(0.75, SkillCalculator.mechanics(spear), 1e-9);
        spear.techniques.put(Technique.SPEAR_MACE_COMBO, 4);
        assertEquals((0.375 + 0.3) / 0.8, SkillCalculator.mechanics(spear), 1e-9, "one hit can still raise the score");
        spear.techniques.clear();
        spear.maceHits = 1;
        assertEquals(0.75 * 0.5 / 0.8, SkillCalculator.mechanics(spear), 1e-9, "one hit with each");
    }

    // ---- Re-totem ----

    /** B pops, waits and (maybe) takes the spare, then A finishes B after another wait. */
    private FightRecord.Participant pop(boolean spare, int takenAfter, int diesAfter) {
        arena.active(A, B).hit(A, B, 10).hit(B, A, 10);
        arena.sessions.onTotemPop(B, A, spare);
        if (takenAfter >= 0) {
            arena.run(takenAfter);
            arena.sessions.onTotemEquipped(B);
        }
        if (diesAfter >= 0) {
            arena.run(diesAfter - Math.max(0, takenAfter)).hit(A, B, 5);
            arena.sessions.onDeath(B, A, List.of());
        }
        arena.run(502);
        return arena.last(B);
    }

    private void assertRetotem(FightRecord.Participant p, int done, Double ticks, int failed) {
        assertEquals(done, p.retotems);
        assertEquals(ticks, p.avgRetotemTicks);
        assertEquals(failed, p.failedRetotems);
    }

    @Test
    void fastRetotemIsTimed() {
        assertRetotem(pop(true, 10, 200), 1, 10.0, 0);
    }

    @Test
    void theWindowIsInclusive() {
        assertRetotem(pop(true, 60, -1), 1, 60.0, 0);
    }

    @Test
    void shieldOrHealFirstIsNoFailure() {
        assertRetotem(pop(true, 61, -1), 0, null, 0);
        assertNull(SkillCalculator.judgedRetotemTicks(null, 0, 0));
    }

    @Test
    void survivingWithoutTheSpareIsNoFailure() {
        assertRetotem(pop(true, -1, 101), 0, null, 0);
    }

    @Test
    void dyingWithTheSpareInTheInventoryIsAFailure() {
        FightRecord.Participant p = pop(true, -1, 100);
        assertRetotem(p, 0, null, 1);
        assertEquals(0.0, p.fightStyle.get("retotem_speed"));
    }

    @Test
    void noSpareMeansNothingToJudge() {
        assertRetotem(pop(false, -1, 20), 0, null, 0);
        arena.millis += 3_600_000;
        assertRetotem(pop(false, 10, 30), 0, null, 0); // picked up after the pop
    }

    @Test
    void poppingAgainProvesTheRetotem() {
        arena.hit(A, B, 5);
        arena.sessions.onTotemPop(B, A, true);
        assertTrue(arena.sessions.awaitsRetotem(B));
        arena.run(5);
        arena.sessions.onTotemPop(B, A, false);
        assertFalse(arena.sessions.awaitsRetotem(B));
        assertEquals(5.0, SkillCalculator.avgRetotemTicks(fighter(B)));
    }

    @Test
    void voidAndKillAreNoFailedRetotem() {
        arena.hit(A, B, 5);
        arena.sessions.onTotemPop(B, A, true);
        arena.sessions.onUnstoppableDeath(B);
        arena.sessions.onDeath(B, A, List.of());
        arena.run(1);
        assertEquals(0, arena.last(B).failedRetotems);
    }

    @Test
    void aFailedRetotemCostsMechanics() {
        ParticipantState p = critFighter();
        p.retotems = 1;
        p.retotemTicks = 4;
        double clean = SkillCalculator.mechanics(p);
        assertEquals((0.375 + 0.10) / 0.6, clean, 1e-9);
        p.failedRetotems = 1;
        assertEquals(22, SkillCalculator.judgedRetotemTicks(4.0, 1, 1), 1e-9);
        assertEquals((0.375 + 0.05) / 0.6, SkillCalculator.mechanics(p), 1e-9);
    }

    // ---- Debuffs ----

    @Test
    void debuffThrowsAreScoredByDose() {
        assertEquals(0.8, new DebuffThrow(0.8, 0).score(), 1e-9, "clean hit: the splash density");
        assertEquals(0.4, new DebuffThrow(0.8, 0.4).score(), 1e-9, "half of it on oneself");
        assertEquals(0, new DebuffThrow(0.5, 0.9).score(), 1e-9);
        assertEquals(0, new DebuffThrow(0, 0.9).score(), 1e-9);
        assertTrue(new DebuffThrow(0, 0).missed());
        assertFalse(new DebuffThrow(0, 0.9).missed());

        DebuffThrow cloud = new DebuffThrow();
        cloud.reachedOpponent(1);
        cloud.reachedOpponent(2);
        assertEquals(1, cloud.score(), 1e-9);
        cloud.reachedSelf(1);
        assertEquals(0.5, cloud.score(), 1e-9);
    }

    @Test
    void debuffsTakeTheirWeightFromTechniques() {
        ParticipantState p = critFighter();
        p.debuffs.add(new DebuffThrow(1, 0));
        assertEquals((0.375 + 0.10) / 0.6, SkillCalculator.mechanics(p), 1e-9);
        p.debuffs.add(new DebuffThrow(0, 0));
        assertEquals(0.5, SkillCalculator.debuffQuality(p), 1e-9);
        p.maceHits = 2;
        assertEquals((0.375 + 0.05) / 0.8, SkillCalculator.mechanics(p), 1e-9, "20% techniques + 10% debuffs");
        p.debuffs.clear();
        assertNull(SkillCalculator.debuffQuality(p));
        assertEquals(0.375 / 0.8, SkillCalculator.mechanics(p), 1e-9, "30% techniques");
    }

    @Test
    void debuffsAreRecordedOnlyInAFight() {
        arena.sessions.onDebuffSplash(A, 1, 0);
        assertNull(arena.sessions.onDebuffCloud(A));
        arena.active(A, B).hit(A, B, 10).hit(B, A, 10);
        arena.sessions.onDebuffSplash(A, 0.9, 0);
        arena.sessions.onDebuffSplash(A, 0.8, 0.4);
        arena.sessions.onDebuffSplash(A, 0, 0);
        arena.sessions.onDebuffCloud(A).reachedSelf(1);
        arena.run(80).hit(A, B, 1).run(502);
        FightRecord.Participant a = arena.last(A);
        assertEquals(4, a.debuffsThrown);
        assertEquals(1, a.debuffMisses);
        assertEquals(2, a.selfDebuffs);
        assertEquals(0.325, a.debuffQuality);
        assertNull(arena.last(B).debuffQuality);
        JsonObject d = DossierBuilder.build(arena.profiles.get(A), arena.records, 7, arena.millis);
        assertEquals(0.325, d.get("debuff_quality").getAsDouble(), 1e-9);
        assertEquals(2, d.get("self_debuffs").getAsInt());
    }

    // ---- Review ----

    private PlayerReview review(Consumer<FightSample> change) {
        PlayerProfile p = new PlayerProfile(UUID.randomUUID(), "Alex", 1000);
        for (int i = 0; i < 5; i++) {
            FightSample s = new FightSample();
            s.damageRatio = s.mechanics = s.efficiency = s.consistency = 0.6;
            change.accept(s);
            p.samples.add(s);
        }
        p.validFights = 5;
        FightProcessor.recompute(p, c);
        return PlayerReviewAnalyzer.analyze(p, c);
    }

    private static boolean says(PlayerReview r, String text) {
        return r.recommendations.stream().anyMatch(a -> a.contains(text));
    }

    @Test
    void shieldIsAdvisedOnlyToThoseWhoCarryOne() {
        PlayerReview without = review(s -> {
            s.defense = 0.1;
            s.shieldInKit = false;
        });
        assertTrue(Tips.has(without, "defense_no_shield"), Tips.of(without).toString());
        assertFalse(Tips.has(without, "defense"));
        assertTrue(Tips.has(review(s -> {
            s.defense = 0.1;
            s.shieldInKit = true;
        }), "defense"));
        assertTrue(Tips.has(review(s -> s.defense = 0.1), "defense"), "older fights: unknown");
        boolean[] first = {true};
        assertFalse(Tips.has(review(s -> {
            s.defense = 0.1;
            s.shieldInKit = first[0] ? null : false;
            first[0] = false;
        }), "defense"), "what is known wins over older fights");
    }

    @Test
    void failedRetotemsShowUpInTheReview() {
        PlayerReview r = review(s -> s.failedRetotems = 1);
        PlayerReview.MetricResult m = r.weaknesses.stream().filter(w -> w.metric.equals("retotem")).findFirst()
                .orElseThrow();
        assertEquals(40, m.value, 1e-9);
        assertTrue(Tips.has(r, "retotem_failed"), Tips.of(r).toString());
        assertTrue(says(r, "in your inventory: 5."), "the number of failures");
    }

    @Test
    void badDebuffsGetATip() {
        assertTrue(says(review(s -> {
            s.debuffsThrown = 2;
            s.debuffMisses = 1;
        }), "hit nobody: 5 of 10"));
        assertTrue(says(review(s -> {
            s.debuffsThrown = 2;
            s.selfDebuffs = 1;
        }), "also hit you: 5 of 10"));
        assertFalse(says(review(s -> s.debuffsThrown = 2), "Debuff potions"));
        assertFalse(says(review(s -> {
        }), "Debuff potions"));
    }

    // ---- Older files and config ----

    @Test
    void olderFilesLoadWithSafeDefaults() {
        FightSample s = StorageManager.GSON.fromJson(
                "{\"timestamp\":1,\"mechanics\":0.5,\"avg_retotem_ticks\":90.0,\"retotems\":1}", FightSample.class);
        assertNull(s.shieldInKit);
        assertNull(s.debuffQuality);
        assertEquals(0, s.failedRetotems + s.debuffsThrown + s.debuffMisses + s.selfDebuffs);
        assertEquals(90, SkillCalculator.judgedRetotemTicks(s.avgRetotemTicks, s.retotems, s.failedRetotems), 1e-9);

        FightRecord.Participant p = StorageManager.GSON.fromJson("{\"retotems\":1}", FightRecord.Participant.class);
        assertNull(p.shieldInKit);
        assertNull(p.axeInKit);
        assertNull(p.debuffQuality);
        JsonObject json = StorageManager.GSON.toJsonTree(p).getAsJsonObject();
        assertTrue(json.has("failed_retotems") && json.has("debuffs_thrown") && json.has("self_debuffs"));
        assertFalse(json.has("shield_in_kit") || json.has("debuff_quality"), "null = unknown");
    }

    @Test
    void retotemWindowsAreConfigurable() {
        arena.config.techniques.retotemWindowTicks = 5;
        arena.config.techniques.retotemFailTicks = 10;
        assertRetotem(pop(true, -1, 11), 0, null, 0);
        c.techniques.retotemWindowTicks = -1;
        assertNotNull(c.validate());
    }

    @Test
    void axeBreakBeforeTheFightStillCounts() {
        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
        arena.run(5).hit(A, B, 4);
        assertNotNull(SkillCalculator.shieldPlay(fighter(A)));
    }
}
