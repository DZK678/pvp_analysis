package dev.pvpanalysis;

import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.technique.Technique;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Balance of Defense and Resource Efficiency, checked against a real 5 minute netherite fight. */
class DefenseEfficiencyTest {
    private final PvpConfig c = new PvpConfig();

    private static ParticipantState defender(int blocks, int parries, int hitsTaken, int jumpResets) {
        ParticipantState p = new ParticipantState(new UUID(0, 1), new PlayerSnapshot("P", List.of()));
        p.shieldBlocks = blocks;
        p.shieldParries = parries;
        p.meleeHitsTaken = hitsTaken;
        if (jumpResets > 0) p.techniques.put(Technique.JUMP_RESET, jumpResets);
        return p;
    }

    @Test
    void plainBlocksEarnABaseScoreAndParriesAFullOne() {
        assertEquals(0.6, SkillCalculator.defense(defender(10, 0, 0, 0)), 1e-9);
        assertEquals(0.8, SkillCalculator.defense(defender(10, 5, 0, 0)), 1e-9);
        assertEquals(1.0, SkillCalculator.defense(defender(10, 10, 0, 0)), 1e-9);
    }

    @Test
    void jumpResetsFollowASoftCurve() {
        assertEquals(0, SkillCalculator.defense(defender(0, 0, 100, 0)), 1e-9);
        assertEquals(0.75, SkillCalculator.defense(defender(0, 0, 100, 20)), 1e-9);
        assertEquals(0.859, SkillCalculator.defense(defender(0, 0, 100, 25)), 1e-3);
        assertEquals(1, SkillCalculator.defense(defender(0, 0, 100, 40)), 1e-9);
        assertEquals(1, SkillCalculator.defense(defender(0, 0, 100, 80)), 1e-9);
    }

    /** The winner spent 337 on 259 damage with 90.5% useful heals, the loser 354 on 163 with none wasted. */
    @Test
    void cleanLongNetheriteFight() {
        assertEquals(0.619, SkillCalculator.defense(defender(37, 14, 88, 10)), 1e-3);
        double winner = SkillCalculator.resourceEfficiency(337, 259.09, 0.905, 354, 163.03, c);
        double loser = SkillCalculator.resourceEfficiency(354, 163.03, 1.0, 337, 259.09, c);
        assertTrue(winner >= 0.70 && winner <= 0.80, "winner " + winner);
        assertTrue(loser < winner, "loser " + loser);
    }

    @Test
    void spendingLessThanTheOpponentPerDamageHelps() {
        double alone = SkillCalculator.resourceEfficiency(300, 100, null, c);
        assertEquals(0.5, alone, 1e-9);
        assertEquals(0.5 + 0.5 * 0.25 * 0.5, SkillCalculator.resourceEfficiency(300, 100, null, 600, 100, c), 1e-9);
        assertEquals(alone, SkillCalculator.resourceEfficiency(300, 100, null, 300, 100, c), 1e-9, "even");
        assertEquals(alone, SkillCalculator.resourceEfficiency(300, 100, null, 100, 100, c), 1e-9,
                "the thriftier opponent gets the bonus, nobody a penalty");
    }

    @Test
    void anOpponentWhoSpentNothingChangesNothing() {
        double alone = SkillCalculator.resourceEfficiency(300, 100, null, c);
        assertEquals(alone, SkillCalculator.resourceEfficiency(300, 100, null, 0, 0, c), 1e-9);
        assertEquals(alone, SkillCalculator.resourceEfficiency(300, 100, null, 0, 20, c), 1e-9);
        double oneApple = SkillCalculator.resourceEfficiency(300, 100, null, 15, 0, c);
        double many = SkillCalculator.resourceEfficiency(300, 100, null, 150, 0, c);
        assertTrue(oneApple > alone && oneApple - alone < (many - alone) / 2, "one apple is hardly an economy");
        assertEquals(0, SkillCalculator.resourceEfficiency(300, 0, null, 150, 0, c), 1e-9, "no damage, no efficiency");
    }

    @Test
    void efficiencyStaysBetweenZeroAndOne() {
        assertEquals(1, SkillCalculator.resourceEfficiency(0, 100, 1.0, 1000, 1, c), 1e-9);
        for (double heal = 0; heal < 1; heal += 0.05) {
            double less = SkillCalculator.resourceEfficiency(200, 100, heal, c);
            double more = SkillCalculator.resourceEfficiency(200, 100, heal + 0.05, c);
            assertTrue(more > less && less >= 0 && more <= 1, "grows with clean heals at " + heal);
        }
    }

    /** The opponent's spending has to reach the stored sample of a real fight. */
    @Test
    void aFightComparesBothEconomies() {
        Arena arena = new Arena();
        arena.run(1).active(new UUID(0, 1), new UUID(0, 2));
        UUID a = new UUID(0, 1);
        UUID b = new UUID(0, 2);
        for (int i = 0; i < 10; i++) arena.hit(a, b, 10).hit(b, a, 5).run(20);
        for (int i = 0; i < 10; i++) {
            arena.sessions.onItemUsed(a, "minecraft:ender_pearl");
            arena.sessions.onItemUsed(b, "minecraft:ender_pearl");
        }
        arena.run(502);
        assertEquals(SkillCalculator.resourceEfficiency(50, 100, null, 50, 50, c),
                last(arena, a).efficiency, 1e-9);
        assertEquals(SkillCalculator.resourceEfficiency(50, 50, null, c), last(arena, b).efficiency, 1e-9);
    }

    private static FightSample last(Arena arena, UUID id) {
        var samples = arena.profiles.get(id).samples;
        return samples.get(samples.size() - 1);
    }

    @Test
    void oldFilesKeepTheirScores() {
        PlayerProfile p = StorageManager.GSON.fromJson("""
                {"uuid": "00000000-0000-0000-0000-000000000001", "name": "Old", "samples": [
                 {"timestamp": 1, "weight": 1.0, "damage_ratio": 0.5, "mechanics": 0.5, "efficiency": 0.4,
                  "consistency": 1.0, "consumed_value": 517.0, "defense": 0.303}]}""", PlayerProfile.class);
        assertEquals(1000 * (0.5 * 0.35 + 0.5 * 0.30 + 0.4 * 0.20) / 0.85, SkillCalculator.skill(p.samples, c), 1e-6);
        FightRecord r = StorageManager.GSON.fromJson(
                "{\"participants\": [{\"consumed_value\": 517.0, \"armor_wear\": 900}]}", FightRecord.class);
        assertEquals(517, r.participants.get(0).consumedValue, 1e-9);
    }
}
