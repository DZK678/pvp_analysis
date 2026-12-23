package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.combat.VoidReason;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.export.DatasetExporter;
import dev.pvpanalysis.core.model.DamageBucket;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DeathCause;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.EndReason;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.StartLoadout;
import dev.pvpanalysis.core.storage.StorageManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.AXE;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static dev.pvpanalysis.Arena.MACE;
import static dev.pvpanalysis.Arena.SWORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The diagnostic fields collected for offline calibration; none of them takes part in a rating. */
class TelemetryTest {
    private final Arena arena = new Arena();

    /** A kills B after a short even exchange. */
    private void duel() {
        arena.run(1).active(A, B).hit(A, B, 10).hit(B, A, 6).run(80).active(B).hit(A, B, 10);
        arena.sessions.onDeath(B, A, List.of(), DeathCause.PLAYER_MELEE, DamageBucket.MELEE);
        arena.run(1);
    }

    private static PlayerSnapshot start(double health, int ping) {
        return new PlayerSnapshot("p", List.of(),
                new StartLoadout(20, 12, 16, 8, Map.of("strength", 2)), health, ping);
    }

    @Test
    void everyFightCarriesItsSchemaVersionAndSettings() {
        duel();
        FightRecord r = arena.last();
        assertEquals(FightRecord.SCHEMA_VERSION, r.schemaVersion);
        assertEquals("9.9.9", r.modVersion);
        assertEquals(DatasetExporter.balanceHash(arena.config), r.balanceConfigHash);
        assertTrue(r.balanceConfigHash.matches("[0-9a-f]{12}"), r.balanceConfigHash);
        assertEquals(EndReason.DEATH, r.endReason);
        assertNull(r.avgMspt, "no server to measure");

        JsonObject json = StorageManager.GSON.toJsonTree(r).getAsJsonObject();
        assertEquals("death", json.get("end_reason").getAsString());
        JsonObject b = json.getAsJsonArray("participants").get(1).getAsJsonObject();
        assertEquals("player_melee", b.get("death_cause").getAsString());
        assertEquals("melee", b.get("killing_blow_kind").getAsString());
        assertTrue(b.keySet().containsAll(Set.of("damage_by_kind", "unattributed_damage_taken", "self_damage",
                "first_hit_ms", "glide_ticks", "pearls_used", "crystals_placed", "anchors_charged")), b.toString());
        assertTrue(!json.getAsJsonArray("participants").get(0).getAsJsonObject().has("death_cause"),
                "only the dead have one");
    }

    @Test
    void theSettingsHashIgnoresWebhookPermissionsAndAdminSettings() {
        PvpConfig c = new PvpConfig();
        String hash = DatasetExporter.balanceHash(c);
        c.webhook.url = "https://example.com/hook/secret";
        c.webhook.token = "token";
        c.webhook.enabled = true;
        c.viewOthersPermissionLevel = 4;
        c.silentTracking = false;
        c.topSize = 50;
        assertEquals(hash, DatasetExporter.balanceHash(c));
        c.eloKWin = 25;
        assertNotEquals(hash, DatasetExporter.balanceHash(c));
    }

    @Test
    void theSettingsHashDoesNotDependOnTheOrderOfMapKeys() {
        PvpConfig c = new PvpConfig();
        String hash = DatasetExporter.balanceHash(c);
        Double mace = c.itemValues.remove("minecraft:mace");
        c.itemValues.put("minecraft:mace", mace);
        assertEquals(hash, DatasetExporter.balanceHash(c));
    }

    @Test
    void damageIsSplitByKindAndAddsUp() {
        arena.run(1).active(A, B).hit(B, A, 4)
                .hit(A, B, 1, DamageKind.MELEE, SWORD, 0)
                .hit(A, B, 2, DamageKind.MELEE, MACE, 0)
                .hit(A, B, 3, DamageKind.RANGED, AXE, 0)
                .hit(A, B, 4, DamageKind.CRYSTAL, SWORD, 0)
                .hit(A, B, 5, DamageKind.ANCHOR, SWORD, 0)
                .hit(A, B, 6, DamageKind.CART, SWORD, 0)
                .hit(A, B, 7, DamageKind.OTHER, SWORD, 0)
                .spear(A, B, 8, 3, 0);
        assertEquals(Map.of("melee", 9.0, "mace", 2.0, "ranged", 3.0, "crystal", 4.0, "anchor", 5.0,
                "cart", 6.0, "other", 7.0), finish().participant(A).damageByKind);
        assertEquals(36, arena.last(A).damageDealt);
    }

    /** Lets the running fight expire. */
    private FightRecord finish() {
        arena.run(arena.config.combatTimeoutSeconds * 20 + 2);
        return arena.last();
    }

    @Test
    void environmentAndSelfDamageStayOutOfTheTrade() {
        arena.run(1).active(A, B).hit(A, B, 10).hit(B, A, 6);
        arena.sessions.onEnvironmentDamage(A, 3, false);
        arena.sessions.onEnvironmentDamage(A, 2.5, true);
        arena.run(20);
        arena.sessions.onEnvironmentDamage(B, 4, false);
        arena.run(1).hit(A, B, 1);
        arena.run(20);
        // After the last blow of the fight: not part of it
        arena.sessions.onEnvironmentDamage(A, 7, false);
        finish();
        assertEquals(3, arena.last(A).unattributedDamageTaken);
        assertEquals(2.5, arena.last(A).selfDamage);
        assertEquals(4, arena.last(B).unattributedDamageTaken);
        assertEquals(0, arena.last(B).selfDamage);
        assertEquals(11, arena.last(A).damageDealt);
        assertEquals(6, arena.last(A).damageTaken);
    }

    @Test
    void environmentDamageOutsideAFightIsNotCounted() {
        arena.sessions.onEnvironmentDamage(A, 9, false);
        duel();
        assertEquals(0, arena.last(A).unattributedDamageTaken);
    }

    @Test
    void healthTrajectoryAndClutchDamage() {
        arena.starts.put(A, start(1.0, 40));
        arena.starts.put(B, start(0.8, 40));
        arena.run(1).active(A, B).hit(A, B, 4).hit(B, A, 14);
        arena.sessions.onHealth(A, 0.25);
        for (int i = 0; i < 10; i++) {
            arena.sessions.onVitals(A, 0.25, 40);
            arena.run(1);
        }
        arena.hit(A, B, 5); // below 30%
        arena.sessions.onVitals(A, 0.2, 40);
        arena.run(1);
        arena.sessions.onVitals(A, 0.6, 40);
        arena.run(1).hit(A, B, 3); // healed up again
        arena.sessions.onVitals(A, 0.6, 40);
        arena.run(1);
        // The idle tail until the tag runs out: regeneration and a low point that no longer matter
        arena.sessions.onVitals(A, 0.1, 40);
        arena.run(1);
        arena.sessions.onVitals(A, 1.0, 40);
        finish();

        FightRecord.Participant a = arena.last(A);
        assertEquals(0.2, a.minHpFraction);
        assertEquals(0.6, a.endHpFraction);
        assertEquals(11, a.ticksBelow30pct);
        assertEquals(5, a.damageDealtBelow30pct);
    }

    @Test
    void theDeadEndAtZeroAndKeepTheTicksSpentLow() {
        arena.starts.put(B, start(0.5, 0));
        arena.run(1).active(A, B).hit(A, B, 8).hit(B, A, 6);
        for (int i = 0; i < 5; i++) {
            arena.sessions.onVitals(B, 0.1, 0);
            arena.run(1);
        }
        arena.hit(A, B, 2);
        arena.sessions.onDeath(B, A, List.of(), DeathCause.PLAYER_MELEE, DamageBucket.MELEE);
        arena.run(1);
        assertEquals(0, arena.last(B).minHpFraction);
        assertEquals(0, arena.last(B).endHpFraction);
        assertEquals(5, arena.last(B).ticksBelow30pct);
    }

    @Test
    void healthThatWasNeverSeenIsAbsent() {
        duel();
        assertNull(arena.last(A).minHpFraction);
        assertNull(arena.last(A).endHpFraction);
        assertNull(arena.last(A).ticksBelow30pct);
        assertNull(arena.last(A).damageDealtBelow30pct);
        assertNull(arena.last(A).pingAvgMs);
        assertNull(arena.last(A).pingMaxMs);
        assertNull(arena.last(A).startLoadout);
    }

    @Test
    void pingIsRoundedToStepsOf25() {
        arena.starts.put(A, start(1, 30));
        arena.starts.put(B, start(1, 12));
        arena.run(1).active(A, B).hit(A, B, 10).hit(B, A, 6);
        for (int ping : new int[]{30, 61, 140}) {
            arena.sessions.onVitals(A, 1, ping);
            arena.run(1);
        }
        finish();
        // The first sample of A is the one of the start: (30 + 61 + 140) / 3
        assertEquals(75, arena.last(A).pingAvgMs);
        assertEquals(150, arena.last(A).pingMaxMs);
        assertEquals(0, arena.last(B).pingAvgMs);
        assertEquals(0, arena.last(B).pingMaxMs);
    }

    @Test
    void theStartingLoadoutIsKept() {
        arena.starts.put(A, start(1, 0));
        duel();
        StartLoadout l = arena.last(A).startLoadout;
        assertEquals(20, l.armorPoints);
        assertEquals(12, l.armorToughness);
        assertEquals(16, l.protectionEpf);
        assertEquals(8, l.weaponAttackDamage);
        assertEquals(Map.of("strength", 2), l.effectsAtStart);
    }

    @Test
    void rhythmOfTheExchange() {
        // A hits at ticks 0, 10, 50; B answers 4 ticks after the first and 20 after the second
        arena.run(1).active(A, B).hit(A, B, 3).run(4).hit(B, A, 3).run(6).hit(A, B, 3).hit(A, B, 1)
                .run(20).hit(B, A, 3).run(20).hit(A, B, 3);
        FightRecord r = finish();
        FightRecord.Participant a = r.participant(A);
        FightRecord.Participant b = r.participant(B);
        assertEquals(0, a.firstHitMs);
        assertEquals(200, b.firstHitMs);
        assertEquals(1250, a.hitIntervalAvgMs, "two hits in one tick are one");
        assertEquals(1250, a.hitIntervalMedianMs);
        assertEquals(1300, b.hitIntervalAvgMs);
        assertEquals(600, b.counterHitMedianMs, "answers after 4 and 20 ticks: median of 200 and 1000");
    }

    @Test
    void rhythmNeedsEnoughHits() {
        arena.run(1).active(A, B).hit(A, B, 10).run(80).hit(A, B, 10);
        FightRecord r = finish();
        assertEquals(4000, r.participant(A).hitIntervalMedianMs);
        assertNull(r.participant(A).counterHitMedianMs);
        assertNull(r.participant(B).firstHitMs);
        assertNull(r.participant(B).hitIntervalAvgMs);
    }

    @Test
    void glidingAndPlacedExplosives() {
        arena.run(1).active(A, B).hit(A, B, 10).hit(B, A, 6);
        arena.sessions.onCrystalPlaced(A);
        arena.sessions.onCrystalPlaced(A);
        arena.sessions.onAnchorCharged(A);
        arena.sessions.onItemUsed(A, "minecraft:ender_pearl");
        for (int i = 0; i < 3; i++) {
            arena.sessions.onGliding(A);
            arena.sessions.onGliding(A); // a hit while gliding reports it again in the same tick
            arena.run(1);
        }
        arena.hit(A, B, 1).run(1);
        arena.sessions.onGliding(A); // flying away after the fight
        finish();
        assertEquals(3, arena.last(A).glideTicks);
        assertEquals(2, arena.last(A).crystalsPlaced);
        assertEquals(1, arena.last(A).anchorsCharged);
        assertEquals(1, arena.last(A).pearlsUsed);
        assertEquals(0, arena.last(B).crystalsPlaced);
    }

    @Test
    void msptIsAveragedUpToTheLastBlow() {
        arena.run(1).active(A, B).hit(A, B, 10).hit(B, A, 6);
        for (int i = 0; i < 4; i++) {
            arena.sessions.onServerTickTime(i < 2 ? 10 : 25);
            arena.run(1);
        }
        arena.hit(A, B, 1).run(1);
        arena.sessions.onServerTickTime(500); // the idle tail
        finish();
        assertEquals(18, arena.last().avgMspt, "17.5 rounded");
    }

    @Test
    void howAFightEnded() {
        arena.run(1).active(A, B).hit(A, B, 10).hit(B, A, 6);
        assertEquals(EndReason.TIMEOUT, finish().endReason);

        arena.brawl().quit(B, DisconnectReason.MANUAL).run(2);
        assertEquals(EndReason.COMBAT_LOG, arena.last().endReason);
        assertNull(arena.last(B).deathCause, "not killed");

        arena.brawl().quit(B, DisconnectReason.KICK).run(2);
        assertEquals(EndReason.CANCEL, arena.last().endReason);

        arena.brawl();
        arena.sessions.closeAll();
        assertEquals(EndReason.SHUTDOWN, arena.last().endReason);

        arena.brawl();
        arena.sessions.cancel(A, VoidReason.KILL_COMMAND);
        assertEquals(EndReason.CANCEL, arena.last().endReason);
    }

    @Test
    void mergingTwoFightsKeepsBothSidesOfTheTelemetry() {
        UUID d = new UUID(0, 4);
        arena.run(1).active(A, B, C, d).hit(A, B, 3).hit(C, d, 3); // two fights that become one
        arena.sessions.onEnvironmentDamage(C, 2, false);
        arena.run(10).hit(C, B, 3);
        finish();
        assertEquals(2, arena.last(C).unattributedDamageTaken);
        assertEquals(0, arena.last(C).firstHitMs);
        assertEquals(500, arena.last(C).hitIntervalMedianMs);
    }

    @Test
    void oldHistoryLinesAreReadWithoutTheNewFields(@TempDir Path dir) throws Exception {
        String old = "{\"fight_id\":\"00000000-0000-0000-0000-000000000009\",\"timestamp\":1700000000000,"
                + "\"participants\":[{\"uuid\":\"" + A + "\",\"name\":\"p1\",\"outcome\":\"WIN\",\"damage_dealt\":20.0}]}";
        Files.writeString(dir.resolve("fights_history.jsonl"), old + "\n");
        StorageManager storage = new StorageManager(dir);
        try {
            FightRecord r = storage.lastFight(A).join();
            assertNotNull(r);
            assertNull(r.schemaVersion);
            assertNull(r.endReason);
            assertNull(r.participant(A).selfDamage);
            assertNull(r.participant(A).damageByKind);
            assertNull(r.participant(A).glideTicks);
            var export = storage.exportDataset(new JsonObject(), 1_700_000_000_000L).join();
            JsonObject line = JsonParser.parseString(Files.readAllLines(export.file()).get(1)).getAsJsonObject();
            assertEquals(Set.of("fight_id", "timestamp", "participants"), line.keySet());
            assertEquals(Set.of("uuid", "outcome", "damage_dealt"),
                    line.getAsJsonArray("participants").get(0).getAsJsonObject().keySet());
        } finally {
            storage.close();
        }
    }

    @Test
    void theExportOfARealRecordHasTheNewFieldsAndNobodyInIt(@TempDir Path dir) throws Exception {
        arena.starts.put(A, start(1, 60));
        arena.starts.put(B, start(1, 60));
        duel();
        StorageManager storage = new StorageManager(dir);
        try {
            storage.append(arena.last());
            var metadata = DatasetExporter.metadata(new dev.pvpanalysis.core.export.Environment(
                    "9.9.9", "fabric", "1", "1.21.1"), arena.config, arena.millis);
            var export = storage.exportDataset(metadata, arena.millis).join();
            String text = Files.readString(export.file());
            assertTrue(!text.matches("(?s).*[0-9a-f]{8}-[0-9a-f]{4}-.*"), "a uuid is left");
            assertTrue(!text.contains("\"name\""), "a name is left");
            List<String> lines = Files.readAllLines(export.file());
            JsonObject m = JsonParser.parseString(lines.get(0)).getAsJsonObject();
            assertEquals(4, m.get("dataset_version").getAsInt());
            JsonObject fight = JsonParser.parseString(lines.get(1)).getAsJsonObject();
            assertEquals(m.get("balance_config_hash"), fight.get("balance_config_hash"));
            for (String key : List.of("schema_version", "mod_version", "end_reason")) assertTrue(fight.has(key), key);
            JsonObject a = fight.getAsJsonArray("participants").get(0).getAsJsonObject();
            assertEquals(8, a.getAsJsonObject("start_loadout").get("weapon_attack_damage").getAsDouble());
            assertEquals(50, a.get("ping_avg_ms").getAsInt());
            assertEquals(20, a.getAsJsonObject("damage_by_kind").get("melee").getAsDouble());
        } finally {
            storage.close();
        }
    }
}
