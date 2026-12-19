package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.ArmorPiece;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.OpponentScaling;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.text.Texts;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fighting styles, shield punishes, fight weight, armour pressure and opponent scaling. */
class SmpBalanceTest {
    private final PvpConfig c = new PvpConfig();
    private final Arena arena = new Arena().run(1);

    private static ParticipantState state() {
        return new ParticipantState(UUID.randomUUID(), new PlayerSnapshot("p", List.of()));
    }

    private static FightSample sample(double all) {
        FightSample s = new FightSample();
        s.damageRatio = s.mechanics = s.efficiency = s.consistency = all;
        return s;
    }

    private static List<FightSample> samples(int n, double all) {
        List<FightSample> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(sample(all));
        return out;
    }

    private ParticipantState fighter(UUID id) {
        return arena.sessions.sessions().iterator().next().participant(id);
    }

    // ---- 1. Styles and shields ----

    @Test
    void critCurveIsSoft() {
        assertEquals(0, SkillCalculator.critScore(0), 1e-9);
        assertEquals(0.66, SkillCalculator.critScore(0.25), 0.005);
        assertEquals(0.75, SkillCalculator.critScore(0.30), 1e-9);
        assertEquals(1, SkillCalculator.critScore(0.60), 1e-9);
        assertEquals(1, SkillCalculator.critScore(1.0), 1e-9);
    }

    @Test
    void critsOnABrokenShieldRaiseTheCritScore() {
        ParticipantState p = state();
        p.meleeHits = 10;
        p.crits = 3;
        p.punishCrits = 1;
        assertEquals(0.85, SkillCalculator.critScore(p), 1e-9);
        p.punishCrits = 9;
        assertEquals(0.95, SkillCalculator.critScore(p), 1e-9, "at most 0.2");
    }

    @Test
    void stylesAreSymmetricAndMasteringBothIsBest() {
        assertEquals(SkillCalculator.styleScore(0.9, 0.1), SkillCalculator.styleScore(0.1, 0.9), 1e-9);
        assertEquals(0.75, SkillCalculator.styleScore(1, 0), 1e-9);
        assertEquals(1, SkillCalculator.styleScore(1, 1), 1e-9);

        ParticipantState combo = state();
        combo.meleeHits = 20;
        combo.comboHits = 6;
        combo.maxCombo = 6;
        ParticipantState crit = state();
        crit.meleeHits = 20;
        crit.crits = 6;
        assertEquals(SkillCalculator.mechanics(crit), SkillCalculator.mechanics(combo), 1e-9, "30% either way");
    }

    @Test
    void sprintHitsAddToTheComboScore() {
        ParticipantState p = state();
        p.meleeHits = 10;
        p.comboHits = 3;
        p.maxCombo = 3;
        assertEquals(0.4, SkillCalculator.comboScore(p), 1e-9);
        p.sprintHits = 5;
        assertEquals(0.5, SkillCalculator.comboScore(p), 1e-9);
    }

    @Test
    void punishingABrokenShieldIsWorthMoreThanBreakingIt() {
        arena.active(A, B).hit(A, B, 1);
        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
        assertEquals(0, fighter(A).punishedBreaks);
        double broken = SkillCalculator.mechanics(fighter(A));
        arena.run(10).hit(A, B, 4);
        arena.sessions.onCrit(A, B);
        arena.run(5).hit(A, B, 4);
        assertEquals(1, fighter(A).punishedBreaks, "once per break");
        assertEquals(1, fighter(A).punishCrits);
        assertTrue(SkillCalculator.mechanics(fighter(A)) >= broken + 0.1);

        arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
        arena.run(21).hit(A, B, 4);
        assertEquals(1, fighter(A).punishedBreaks, "too late");
    }

    @Test
    void shieldPlayCountsOnlyWhenTheOpponentBlocked() {
        ParticipantState p = state();
        p.meleeHits = 10;
        p.crits = 6;
        p.axeInKit = true;
        p.maceDamage = 10;
        p.techniques.put(dev.pvpanalysis.core.technique.Technique.STUN_SLAM, 2);
        assertNull(SkillCalculator.shieldPlay(p));
        double earned = 0.75 * 0.5 + 0.75 * 0.3;
        assertEquals(earned / 0.8, SkillCalculator.mechanics(p), 1e-9, "its weight goes to style and techniques");
        p.hitsBlocked = 1;
        assertEquals(0, SkillCalculator.shieldPlay(p), 1e-9);
        assertEquals(earned, SkillCalculator.mechanics(p), 1e-9, "a shield that was never broken");
    }

    @Test
    void blocksAreCountedForTheAttackerEvenBeforeTheFight() {
        arena.gear.put(A, List.of(Arena.AXE));
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD);
        arena.run(5).hit(A, B, 4);
        assertEquals(1, fighter(A).hitsBlocked);
        assertEquals(0, fighter(B).hitsBlocked, "A never blocked");
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD);
        assertEquals(2, fighter(A).hitsBlocked);
        assertNotNull(SkillCalculator.shieldPlay(fighter(A)));
        assertNull(SkillCalculator.shieldPlay(fighter(B)));
    }

    private PlayerReview review(double level, double crit, double combo) {
        PlayerProfile p = new PlayerProfile(UUID.randomUUID(), "Alex", 1000);
        for (FightSample s : samples(5, level)) {
            s.mechanics = level - 0.1;
            s.critRate = 0.1;
            s.maxCombo = 2;
            s.critScore = crit;
            s.comboScore = combo;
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
    void reviewNeverScoldsTheSecondStyle() {
        String crits = "Land more crits";
        String combos = "Build combos";
        PlayerReview combo = review(0.5, 0.1, 0.9);
        assertFalse(says(combo, crits) || says(combo, combos));
        assertTrue(says(combo, "Add techniques"));
        PlayerReview crit = review(0.5, 0.9, 0.1);
        assertFalse(says(crit, crits) || says(crit, combos));
        assertTrue(says(review(0.5, 0.1, 0.4), combos), "no strong style: build on the one they lean to");
        assertTrue(says(review(0.5, 0.4, 0.1), crits));
    }

    @Test
    void secondStyleIsRoomToGrowForHighTiers() {
        assertTrue(says(review(0.88, 0.2, 0.9), Texts.ADVICE_MECHANICS_SECOND_CRITS.english()));
        assertTrue(says(review(0.88, 0.9, 0.2), Texts.ADVICE_MECHANICS_SECOND_COMBO.english()));
        assertTrue(says(review(0.88, 0.9, 0.8), "Add techniques"));
    }

    // ---- 3. Short fights, consistency, outliers ----

    @Test
    void quickdropWeighsLessThanALongDuel() {
        assertEquals(1, SkillCalculator.lengthWeight(30, 16, c), 1e-9);
        assertEquals(1, SkillCalculator.lengthWeight(500, 200, c), 1e-9);
        double quick = SkillCalculator.lengthWeight(3, 3, c);
        assertTrue(quick > 0.35 && quick < 0.5, "" + quick);

        FightRecord f = arena.duel(A, B);
        assertTrue(f.participant(B).skillWeight < 0.5);
        assertEquals(12, f.participant(A).eloAfter - f.participant(A).eloBefore, 1e-9, "Elo moves in full");
        assertEquals(-6, f.participant(B).eloAfter - f.participant(B).eloBefore, 1e-9);
    }

    @Test
    void consistencyWaitsForFiveFights() {
        List<FightSample> fights = samples(3, 0.8);
        fights.get(1).consistency = 0;
        assertEquals(800, SkillCalculator.skill(fights, c), 1e-6, "one loss of three says nothing yet");
        fights.addAll(samples(2, 0.8));
        assertTrue(SkillCalculator.skill(fights, c) < 800);

        List<FightSample> repeats = samples(5, 0.8);
        repeats.get(0).repeat = true;
        assertFalse(SkillCalculator.hasConsistency(repeats, c), "repeat fights do not count");
    }

    @Test
    void consistencyAloneStillGivesAScore() {
        c.skillWeights.damageRatio = c.skillWeights.mechanics = c.skillWeights.resourceEfficiency = 0;
        assertEquals(700, SkillCalculator.skill(samples(2, 0.7), c), 1e-6);
    }

    @Test
    void oneDisasterDoesNotCancelASeries() {
        List<FightSample> fights = samples(5, 0.8);
        fights.add(sample(0.1));
        // 600+ points below the rest: the full discount
        assertEquals((5 * 800 + 0.35 * 100) / 5.35, SkillCalculator.skill(fights, c), 1e-6);
        fights.add(sample(0.1));
        assertTrue(SkillCalculator.skill(fights, c) < 700, "only one fight is forgiven");
        assertEquals(800 - 10, SkillCalculator.skill(with(samples(4, 0.8), 0.75), c), 1e-6, "not an outlier");
        assertEquals((3 * 800 + 100) / 4.0, SkillCalculator.skill(with(samples(3, 0.8), 0.1), c), 1e-6, "too few");
    }

    private static List<FightSample> with(List<FightSample> fights, double last) {
        fights.add(sample(last));
        return fights;
    }

    // ---- 4. Armour pressure ----

    @Test
    void repairsNeverHideArmorWear() {
        Object helmet = new Object();
        Object other = new Object();
        ArmorPiece[] worn = {new ArmorPiece(helmet, 10, 100)};
        assertEquals(5, ArmorPiece.lost(worn, new ArmorPiece[]{new ArmorPiece(helmet, 15, 100)}));
        assertEquals(0, ArmorPiece.lost(worn, new ArmorPiece[]{new ArmorPiece(helmet, 2, 100)}), "mended");
        assertEquals(0, ArmorPiece.lost(worn, new ArmorPiece[]{new ArmorPiece(other, 90, 100)}), "swapped");
        assertEquals(90, ArmorPiece.lost(worn, new ArmorPiece[]{ArmorPiece.NONE}), "broke");
        assertEquals(0, ArmorPiece.lost(new ArmorPiece[]{ArmorPiece.NONE}, worn), "put on");
    }

    private void wear(UUID from, UUID to, int wear) {
        arena.hit(new Hit(from, to, 2, DamageKind.MELEE, Arena.SWORD, 0, wear));
    }

    @Test
    void armorWearAndBottlesAreRecordedForBothSides() {
        arena.active(A, B);
        wear(A, B, 7);
        arena.sessions.onItemUsed(B, "minecraft:experience_bottle");
        arena.sessions.onItemUsed(B, "minecraft:experience_bottle");
        wear(A, B, 8);
        wear(B, A, 3);
        arena.run(502);
        assertEquals(15, arena.last(B).armorWear);
        assertEquals(3, arena.last(B).armorWearDealt);
        assertEquals(15, arena.last(A).armorWearDealt);
        assertEquals(2, arena.last(B).xpBottlesUsed);
        assertEquals(0, arena.last(A).xpBottlesUsed);
    }

    @Test
    void armorPressureCountsOnlyInLongFights() {
        ParticipantState p = state();
        p.dealt = p.taken = 100;
        p.hitsDealt = p.hitsTaken = 20;
        p.armorDurabilityDealt = 60;
        p.armorDurabilityLost = 20;
        assertEquals(0.5, SkillCalculator.damageTrade(p, c), 1e-9, "a scuffle");
        p.armorDurabilityDealt = 300;
        p.armorDurabilityLost = 100;
        assertEquals(0.5 * 0.7 + 0.75 * 0.3, SkillCalculator.damageTrade(p, c), 1e-9);
        p.armorDurabilityDealt = 0;
        p.armorDurabilityLost = 400;
        assertEquals(0.5, SkillCalculator.damageTrade(p, c), 1e-9, "an opponent without armour has none to lose");
        p.hitsDealt = 0;
        p.dealt = 0;
        assertEquals(0, SkillCalculator.damageTrade(p, c), 1e-9);
    }

    // ---- 5. Opponent scaling ----

    private OpponentScaling against(double own, double opponent, int opponentFights) {
        return OpponentScaling.of(own, 10, List.of(new OpponentScaling.Opponent(opponent, opponentFights, 20)), c);
    }

    @Test
    void unknownOpponentsChangeNothing() {
        assertEquals(OpponentScaling.NONE, against(500, 900, 2));
        assertEquals(OpponentScaling.NONE, OpponentScaling.of(500, 10, List.of(), c));
        assertEquals(1 / 3.0, against(500, 900, 3).edge(), 1e-9);
        assertEquals(1, against(500, 900, 5).edge(), 1e-9);
        assertEquals(0, against(500, 560, 5).edge(), 1e-9, "an even match");
        assertEquals(-1, against(800, 300, 5).edge(), 1e-9);
    }

    @Test
    void holdingAgainstAStrongerOpponentPaysMore() {
        FightSample even = sample(0.5);
        FightSample strong = sample(0.5);
        strong.opponentEdge = 1;
        // 1000 * (0.35 * 0.5 * 0.25 + 0.30 * 0.25 * 0.25)
        assertEquals(62.5, SkillCalculator.fightScore(strong, c) - SkillCalculator.fightScore(even, c), 1e-9);
        FightSample crushed = sample(0);
        crushed.opponentEdge = 1;
        assertEquals(0, SkillCalculator.fightScore(crushed, c), 1e-9);
    }

    @Test
    void farmingNewcomersHitsACeiling() {
        assertEquals(450, against(400, 200, 5).ceiling(), 1e-9, "200 + 250");
        assertEquals(800, against(800, 200, 5).ceiling(), 1e-9, "a proven Skill is never dragged down");
        assertNull(against(500, 900, 5).ceiling());
        OpponentScaling unproven = OpponentScaling.of(0, 0, List.of(new OpponentScaling.Opponent(200, 5, 20)), c);
        assertEquals(450, unproven.ceiling(), 1e-9);
        assertEquals(0, unproven.edge(), 1e-9);

        FightSample s = sample(1);
        s.scoreCeiling = 450.0;
        assertEquals(450, SkillCalculator.fightScore(s, c), 1e-9);
    }

    @Test
    void winsOverWeakOpponentsWeighLessButLossesDoNot() {
        arena.duel(A, B);
        arena.profiles.get(A).skill = 900;
        arena.profiles.get(A).validFights = 10;
        arena.profiles.get(B).skill = 200;
        arena.profiles.get(B).validFights = 10;
        arena.millis += 3_600_000;
        double win = arena.duel(A, B).participant(A).skillWeight;
        assertEquals(200, arena.last(A).opponentSkill, 1e-9);
        arena.profiles.get(A).skill = 900;
        arena.profiles.get(B).skill = 200;
        arena.millis += 3_600_000;
        double loss = arena.duel(B, A).participant(A).skillWeight;
        assertEquals(0.5 * loss, win, 1e-3);
    }

    @Test
    void eloDoesNotTouchOpponentScaling() {
        arena.duel(A, B);
        arena.profiles.get(B).elo = 3000;
        arena.millis += 3_600_000;
        assertNull(arena.duel(A, B).participant(A).opponentSkill, "B has one valid fight only");
    }

    // ---- 7. Older files ----

    @Test
    void filesFromBeforeTheseFieldsStillLoad() {
        String old = "{\"timestamp\":1,\"weight\":1.0,\"damage_ratio\":0.6,\"mechanics\":0.5,\"efficiency\":0.7,"
                + "\"consistency\":1.0,\"crit_rate\":0.3,\"max_combo\":4,\"style\":{}}";
        FightSample s = StorageManager.GSON.fromJson(old, FightSample.class);
        assertEquals(1000 * (0.6 * 0.35 + 0.5 * 0.30 + 0.7 * 0.20 + 0.15), SkillCalculator.fightScore(s, c), 1e-9);
        assertNull(s.critScore);
        assertFalse(s.repeat);

        FightRecord.Participant p = StorageManager.GSON.fromJson("{\"armor_wear\":12}", FightRecord.Participant.class);
        assertEquals(12, p.armorWear);
        assertEquals(0, p.xpBottlesUsed);
        assertNull(p.skillWeight);

        p.critScore = 0.5;
        JsonObject json = JsonParser.parseString(StorageManager.GSON.toJson(p)).getAsJsonObject();
        assertTrue(json.has("armor_wear_dealt") && json.has("xp_bottles_used") && json.has("crit_score"));
        assertFalse(json.has("opponent_skill"), "null = unknown");
    }

    @Test
    void newSettingsAreValidated() {
        assertNull(c.validate());
        c.opponentFullFights = 2;
        assertNotNull(c.validate());
        c.opponentFullFights = 5;
        c.outlierFightWeight = 1.5;
        assertNotNull(c.validate());
    }
}
