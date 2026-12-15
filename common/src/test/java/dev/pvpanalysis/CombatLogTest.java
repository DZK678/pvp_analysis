package dev.pvpanalysis;

import com.google.gson.JsonObject;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.DisconnectStatus;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.storage.StorageManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static dev.pvpanalysis.core.model.DisconnectReason.KICK;
import static dev.pvpanalysis.core.model.DisconnectReason.MANUAL;
import static dev.pvpanalysis.core.model.DisconnectReason.SERVER_SHUTDOWN;
import static dev.pvpanalysis.core.model.DisconnectReason.TIMEOUT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatLogTest {
    private static final int GRACE = 45 * 20;
    private final Arena arena = new Arena();

    private void assertNotPenalized(DisconnectReason reason) {
        FightRecord.Participant b = arena.last(B);
        assertEquals(1, arena.records.size());
        assertEquals(reason, b.disconnectReason);
        assertEquals(DisconnectStatus.NOT_PENALIZED, b.disconnectStatus);
        assertFalse(b.combatLogged);
        assertEquals(Outcome.DRAW, b.outcome);
        assertEquals(1000, arena.elo(B));
        assertEquals(1000, arena.elo(A));
    }

    @Test
    void classifiesVanillaReasons() {
        assertEquals(SERVER_SHUTDOWN, DisconnectReason.fromKey("multiplayer.disconnect.server_shutdown"));
        assertEquals(TIMEOUT, DisconnectReason.fromKey("disconnect.timeout"));
        assertEquals(TIMEOUT, DisconnectReason.fromKey("disconnect.genericReason"), "connection reset");
        assertEquals(TIMEOUT, DisconnectReason.fromKey("multiplayer.disconnect.duplicate_login"),
                "coming back before the server noticed the lost connection");
        assertEquals(MANUAL, DisconnectReason.fromKey("disconnect.endOfStream"));
        assertEquals(MANUAL, DisconnectReason.fromKey("multiplayer.disconnect.generic"));
        assertEquals(KICK, DisconnectReason.fromKey("multiplayer.disconnect.kicked"));
        assertEquals(KICK, DisconnectReason.fromKey("multiplayer.disconnect.idling"));
        assertEquals(KICK, DisconnectReason.fromKey(null), "/kick with a custom text");
    }

    @Test
    void manualQuitCostsOnlyElo() {
        arena.brawl().quit(B, MANUAL).run(1);
        FightRecord.Participant b = arena.last(B);
        assertTrue(b.combatLogged);
        assertEquals(MANUAL, b.disconnectReason);
        assertEquals(DisconnectStatus.COMBAT_LOG, b.disconnectStatus);
        assertEquals(Outcome.LOSS, b.outcome);
        assertEquals(994, arena.elo(B), 1e-9);
        assertFalse(b.skillCounted);
        assertEquals(0, arena.profiles.get(B).samples.size());
        assertEquals(0, b.lostLootValue);
        assertEquals(1, arena.profiles.get(B).combatLogs);
        assertTrue(arena.last(A).skillCounted, "the opponent had a real fight");
        assertNull(arena.last(A).disconnectReason);
    }

    @ParameterizedTest
    @EnumSource(value = DisconnectReason.class, names = {"KICK", "SERVER_SHUTDOWN"})
    void serverSideDisconnectIsNeverCombatLog(DisconnectReason reason) {
        arena.config.killOnCombatLog = true;
        arena.loot = List.of(ItemInfo.of("minecraft:mace", 1));
        arena.brawl().quit(B, reason).run(1);
        assertNotPenalized(reason);
        assertEquals(0, arena.last(B).lostLootValue);
    }

    @Test
    void stoppingServerRecordsShutdown() {
        arena.brawl().sessions.closeAll();
        arena.quit(B, SERVER_SHUTDOWN);
        assertNotPenalized(SERVER_SHUTDOWN);
    }

    @Test
    void quitOutsideCombatIsHarmless() {
        arena.run(1).hit(A, B, 10).run(600).quit(B, MANUAL).run(1);
        assertEquals(1, arena.records.size());
        assertNull(arena.last(B).disconnectReason);
    }

    // ---- Damage threshold ----

    @Test
    void quitAfterAccidentalHitIsNotCombatLog() {
        arena.run(1).active(B).hit(A, B, 7.9).run(5).quit(B, MANUAL).run(1);
        assertNotPenalized(MANUAL);
    }

    @Test
    void attackerMayLeaveAfterAccidentalHitToo() {
        arena.run(1).active(A).hit(B, A, 7.9).run(5).quit(B, MANUAL).run(1);
        assertNotPenalized(MANUAL);
    }

    @Test
    void thresholdDamageMakesQuitCombatLog() {
        arena.run(1).active(B).hit(A, B, 4).run(5).hit(A, B, 4).quit(B, MANUAL).run(1);
        assertTrue(arena.last(B).combatLogged);
        assertEquals(994, arena.elo(B), 1e-9);
        assertFalse(arena.last(A).skillCounted, "too short for Skill");
    }

    @Test
    void exchangeOfHitsMakesQuitCombatLog() {
        arena.run(1).hit(A, B, 1).hit(B, A, 1).quit(B, MANUAL).run(1);
        assertTrue(arena.last(B).combatLogged);
    }

    @Test
    void thresholdIsConfigurable() {
        arena.config.combatLogMinDamage = 2;
        arena.run(1).active(B).hit(A, B, 2).quit(B, MANUAL).run(1);
        assertTrue(arena.last(B).combatLogged);
    }

    @Test
    void damageBeforeDeathDoesNotCountTowardsThreshold() {
        arena.run(1).active(A, B, C).hit(A, B, 10).hit(B, A, 10).hit(A, C, 10).hit(C, A, 10);
        arena.sessions.onDeath(B, A, List.of());
        arena.run(40).hit(A, B, 1).quit(B, MANUAL); // respawned and was poked once
        arena.run(502);
        assertFalse(arena.last(B).combatLogged);
        assertEquals(DisconnectStatus.NOT_PENALIZED, arena.last(B).disconnectStatus);
    }

    // ---- Grace period ----

    @Test
    void returningInTimeCancelsPenalty() {
        arena.brawl().quit(B, TIMEOUT).run(GRACE - 20);
        assertTrue(arena.sessions.isAwaitingReturn(B));
        assertEquals(0, arena.records.size(), "the fight waits for the player");
        arena.join(B);
        assertFalse(arena.sessions.isAwaitingReturn(B));
        arena.run(502);
        FightRecord.Participant b = arena.last(B);
        assertEquals(1, arena.records.size());
        assertEquals(TIMEOUT, b.disconnectReason);
        assertEquals(DisconnectStatus.TIMEOUT_RECOVERED, b.disconnectStatus);
        assertFalse(b.combatLogged);
        assertEquals(Outcome.DRAW, b.outcome);
        assertEquals(1000, arena.elo(B));
        assertEquals(1000, arena.elo(A));
        assertEquals(0, arena.profiles.get(B).combatLogs);
    }

    @Test
    void notReturningIsCombatLog() {
        arena.brawl().quit(B, TIMEOUT).run(GRACE - 1);
        assertEquals(0, arena.records.size());
        arena.run(3);
        FightRecord.Participant b = arena.last(B);
        assertTrue(b.combatLogged);
        assertEquals(TIMEOUT, b.disconnectReason);
        assertEquals(DisconnectStatus.COMBAT_LOG, b.disconnectStatus);
        assertEquals(994, arena.elo(B), 1e-9);
        assertEquals(1012, arena.elo(A), 1e-9);
        assertEquals(4.0, arena.last().durationSeconds, 1e-9, "waiting is not part of the fight");
        arena.join(B).run(1);
        assertEquals(1, arena.records.size());
    }

    @Test
    void fightContinuesAfterReturn() {
        arena.brawl().quit(B, TIMEOUT).run(200).join(B).run(10).active(B).hit(A, B, 10);
        arena.sessions.onDeath(B, A, List.of());
        arena.run(1);
        assertEquals(1, arena.records.size());
        assertEquals(Outcome.LOSS, arena.last(B).outcome);
        assertEquals(DisconnectStatus.TIMEOUT_RECOVERED, arena.last(B).disconnectStatus);
        assertEquals(25, arena.last(B).damageTaken);
    }

    @Test
    void manualQuitAfterReturnIsCombatLog() {
        arena.brawl().quit(B, TIMEOUT).run(200).join(B).run(10).quit(B, MANUAL).run(1);
        assertTrue(arena.last(B).combatLogged);
        assertEquals(MANUAL, arena.last(B).disconnectReason);
        assertEquals(DisconnectStatus.COMBAT_LOG, arena.last(B).disconnectStatus);
    }

    @Test
    void graceChangeAppliesToRunningWait() {
        arena.brawl().quit(B, TIMEOUT).run(200);
        arena.config = Arena.copy(arena.config);
        arena.config.combatLogGraceSeconds = 5;
        arena.run(1);
        assertTrue(arena.last(B).combatLogged);
    }

    @Test
    void ignoredTimeoutIsOnlyRecorded() {
        arena.config.ignoreTimeoutCombatLog = true;
        arena.brawl().quit(B, TIMEOUT).run(1);
        assertNotPenalized(TIMEOUT);
    }

    @Test
    void ignoringTimeoutsAppliesToRunningWait() {
        arena.brawl().quit(B, TIMEOUT).run(100);
        arena.config = Arena.copy(arena.config);
        arena.config.ignoreTimeoutCombatLog = true;
        arena.run(1);
        assertNotPenalized(TIMEOUT);
    }

    @Test
    void timeoutAfterAccidentalHitIsOnlyRecorded() {
        arena.run(1).active(B).hit(A, B, 1).quit(B, TIMEOUT).run(1);
        assertNotPenalized(TIMEOUT);
    }

    @Test
    void stoppingServerCancelsWait() {
        arena.brawl().quit(B, TIMEOUT).run(100).sessions.closeAll();
        assertNotPenalized(TIMEOUT);
    }

    @Test
    void opponentMayLeaveWhileWaiting() {
        arena.brawl().quit(B, TIMEOUT).run(20).quit(A, MANUAL).run(GRACE);
        assertEquals(1, arena.records.size());
        assertFalse(arena.last(A).combatLogged, "there was nobody left to run away from");
        assertEquals(Outcome.WIN, arena.last(A).outcome);
        assertTrue(arena.last(B).combatLogged);
    }

    @Test
    void lateDamageFromAbsentPlayerDoesNotCancelWait() {
        arena.brawl().quit(B, TIMEOUT).run(20).hit(B, A, 3); // e.g. primed TNT
        assertTrue(arena.sessions.isAwaitingReturn(B));
        arena.run(GRACE);
        assertTrue(arena.last(B).combatLogged);
    }

    // ---- killOnCombatLog ----

    @Test
    void killOnCombatLogCountsLootAndSkill() {
        arena.config.killOnCombatLog = true;
        arena.loot = List.of(ItemInfo.of("minecraft:totem_of_undying", 2));
        arena.brawl().quit(B, MANUAL).run(1);
        assertEquals(200, arena.last(B).lostLootValue, 1e-9);
        assertTrue(arena.last(B).skillCounted);
    }

    @Test
    void killAfterTimeoutWaitsForGrace() {
        arena.config.killOnCombatLog = true;
        arena.loot = List.of(ItemInfo.of("minecraft:totem_of_undying", 2));
        arena.brawl().quit(B, TIMEOUT).run(GRACE + 2);
        assertEquals(200, arena.last(B).lostLootValue, 1e-9);

        Arena returned = new Arena();
        returned.config.killOnCombatLog = true;
        returned.loot = arena.loot;
        returned.brawl().quit(B, TIMEOUT).run(100).join(B).run(502);
        assertEquals(0, returned.last(B).lostLootValue);
    }

    @Test
    void recordIsReadableForTheBot() {
        arena.brawl().quit(B, TIMEOUT).run(100).join(B).run(502);
        JsonObject b = StorageManager.GSON.toJsonTree(arena.last(B)).getAsJsonObject();
        assertEquals("TIMEOUT", b.get("disconnect_reason").getAsString());
        assertEquals("timeout_recovered", b.get("disconnect_status").getAsString());
        assertFalse(StorageManager.GSON.toJsonTree(arena.last(A)).getAsJsonObject().has("disconnect_reason"));
    }
}
