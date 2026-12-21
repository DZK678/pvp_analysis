package dev.pvpanalysis;

import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FightTest {
    private final Arena arena = new Arena();

    @Test
    void normalDuelRatesBoth() {
        FightRecord r = arena.run(1).duel(A, B);
        assertTrue(r.valid);
        assertEquals("1v1", r.type);
        assertEquals(Outcome.WIN, r.participant(A).outcome);
        assertEquals(Outcome.LOSS, r.participant(B).outcome);
        assertEquals(1012, arena.profiles.get(A).elo, 1e-9);
        assertEquals(994, arena.profiles.get(B).elo, 1e-9);
        assertTrue(arena.profiles.get(A).skill > arena.profiles.get(B).skill);
        assertEquals(1, arena.profiles.get(A).validFights);
    }

    @Test
    void anOfflineSnapshotKeepsTheKnownName() {
        arena.profiles.put(B, new PlayerProfile(B, "Steve", arena.config.eloStart));
        arena.offline.add(B);
        arena.run(1).duel(A, B);
        assertEquals("Steve", arena.profiles.get(B).name, "not overwritten by the UUID");
        assertEquals("p1", arena.profiles.get(A).name);

        arena.offline.clear();
        arena.run(600).duel(A, B);
        assertEquals("p2", arena.profiles.get(B).name, "a real name still replaces an old one");
    }

    @Test
    void mutualDamageIsValidWithoutKill() {
        arena.run(1).hit(A, B, 4).run(60).hit(B, A, 4).run(502);
        assertTrue(arena.last().valid);
        assertEquals(Outcome.DRAW, arena.last(A).outcome);
        assertEquals(1000, arena.profiles.get(A).elo);
        assertEquals(3.0, arena.last().durationSeconds, 1e-9, "idle tail is not part of the fight");
    }

    @Test
    void smallDamageIsInvalid() {
        arena.run(1).active(B).hit(A, B, 3.9).run(60).hit(B, A, 3.9).run(502);
        assertFalse(arena.last().valid);
        assertEquals(0, arena.profiles.get(A).validFights);
    }

    @Test
    void oneSidedDamageNeedsThreshold() {
        arena.run(1).active(B).hit(A, B, 7).run(60).hit(A, B, 6.9).run(502);
        assertFalse(arena.last().valid);
        arena.active(B).hit(A, B, 7).run(60).hit(A, B, 7).run(502);
        assertTrue(arena.last().valid);
    }

    @Test
    void poppedTotemMakesFightValid() {
        arena.run(1).active(B).hit(A, B, 5).run(60).hit(A, B, 5);
        arena.sessions.onTotemPop(B, A, true);
        arena.run(502);
        assertTrue(arena.last().valid);
        assertEquals(1, arena.last(B).totemsPopped);
    }

    @Test
    void killingAfkPlayerIsInvalid() {
        arena.run(200).active(B).run(101).hit(A, B, 10).run(60).hit(A, B, 10);
        arena.sessions.onDeath(B, A, List.of());
        arena.run(1);
        assertFalse(arena.last().valid);
        assertTrue(arena.last(B).afk);
        assertEquals(1000, arena.profiles.get(A).elo);
        assertEquals(0, arena.profiles.get(A).samples.size());
    }

    @Test
    void shortFightIsInvalidUnlessBurst() {
        arena.run(1).active(B).hit(A, B, 20);
        arena.sessions.onDeath(B, A, List.of());
        arena.run(1);
        assertFalse(arena.last().valid, "sword one-shot under 3 s");

        arena.active(B).hit(A, B, 20, DamageKind.MELEE, Arena.MACE, 10);
        arena.sessions.onDeath(B, A, List.of());
        arena.run(1);
        assertTrue(arena.last().valid, "mace burst");

        Arena crystal = new Arena().run(1).active(B).hit(A, B, 20, DamageKind.CRYSTAL, ItemInfo.EMPTY, 0);
        crystal.sessions.onDeath(B, A, List.of());
        crystal.run(1);
        assertTrue(crystal.last().valid, "crystal burst");

        Arena afk = new Arena().run(200).hit(A, B, 20, DamageKind.CRYSTAL, ItemInfo.EMPTY, 0);
        afk.sessions.onDeath(B, A, List.of());
        afk.run(1);
        assertFalse(afk.last().valid, "burst on an AFK target");
    }

    @Test
    void indirectDeathIsCreditedToLastAttacker() {
        arena.run(1).active(B).hit(A, B, 2).run(100);
        arena.sessions.onDeath(B, null, List.of()); // lava
        arena.run(1);
        assertTrue(arena.last().valid);
        assertEquals(A, arena.last(B).defeatedBy);
        assertEquals(1, arena.last(A).kills);
        assertEquals(1012, arena.profiles.get(A).elo, 1e-9);
    }

    @Test
    void deathAfterTagExpiresIsNotCredited() {
        arena.run(1).active(B).hit(A, B, 2).run(501);
        arena.sessions.onDeath(B, null, List.of());
        arena.run(1);
        assertEquals(1, arena.records.size());
        assertNull(arena.last(B).defeatedBy);
    }

    @Test
    void timerIsRefreshedByHits() {
        arena.run(1).hit(A, B, 1).run(499).hit(B, A, 1).run(499);
        assertTrue(arena.sessions.isInCombat(A));
        assertEquals(0, arena.records.size());
        arena.run(3);
        assertFalse(arena.sessions.isInCombat(A));
        assertEquals(1, arena.records.size());
    }

    @Test
    void timeoutChangeAppliesToRunningFight() {
        arena.run(1).hit(A, B, 1).run(200);
        assertTrue(arena.sessions.isInCombat(A));
        arena.config = Arena.copy(arena.config);
        arena.config.combatTimeoutSeconds = 5;
        assertFalse(arena.sessions.isInCombat(A));
        arena.run(1);
        assertEquals(1, arena.records.size());
    }

    @Test
    void repeatOpponentIsLoggedButNotRated() {
        arena.run(1).duel(A, B);
        double elo = arena.profiles.get(A).elo;
        FightRecord second = arena.run(100).duel(A, B);
        assertTrue(second.participant(A).repeatOpponent);
        assertEquals(elo, arena.profiles.get(A).elo);
        assertEquals(0.25 * arena.profiles.get(A).samples.get(0).weight, arena.profiles.get(A).samples.get(1).weight, 1e-9);
        assertEquals(1, arena.profiles.get(A).validFights);

        arena.millis += 15 * 60_000L;
        arena.duel(A, B);
        assertTrue(arena.profiles.get(A).elo > elo);
    }

    @Test
    void groupKillSplitsByDamageShare() {
        arena.run(1).active(A, B, C).hit(A, C, 15).hit(B, C, 5).run(80).active(C).hit(A, C, 1e-9);
        arena.sessions.onDeath(C, A, List.of());
        arena.run(1);
        FightRecord r = arena.last();
        assertEquals("group", r.type);
        assertEquals(0.75, r.participant(A).damageShare, 1e-3);
        assertEquals(1009, arena.profiles.get(A).elo, 1e-6);
        assertEquals(1003, arena.profiles.get(B).elo, 1e-6);
        assertEquals(994, arena.profiles.get(C).elo, 1e-6);
    }

    @Test
    void separateFightsMergeWhenTheyMeet() {
        java.util.UUID d = new java.util.UUID(0, 4);
        arena.run(1).hit(A, B, 5).run(1).hit(C, d, 5).run(1).hit(C, A, 5);
        assertEquals(1, arena.sessions.sessions().size());
        arena.run(502);
        assertEquals(1, arena.records.size());
        assertEquals(4, arena.last().participants.size());
        assertEquals(5, arena.last(A).damageTaken, 1e-9);
    }

    @Test
    void critOnKillingBlowIsCounted() {
        arena.run(1).active(B).hit(A, B, 20);
        arena.sessions.onDeath(B, A, List.of());
        arena.sessions.onCrit(A, B); // vanilla reports the crit after the death
        arena.run(1);
        assertEquals(1, arena.last(A).crits);
    }

    @Test
    void consumablesOnlyCountInCombat() {
        arena.run(1);
        arena.sessions.onItemUsed(A, "minecraft:golden_apple");
        arena.hit(A, B, 1);
        arena.sessions.onItemUsed(A, "minecraft:golden_apple");
        arena.sessions.onItemUsed(A, "minecraft:bread");
        arena.run(502);
        assertEquals(java.util.Map.of("minecraft:golden_apple", 1), arena.last(A).consumables);
        assertNotNull(arena.last(A).fightStyle.get("sustain"));
    }
}
