package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.VoidReason;
import dev.pvpanalysis.core.export.DatasetExporter;
import dev.pvpanalysis.core.export.Environment;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.HitReach;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.text.Msg;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static dev.pvpanalysis.Arena.SWORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The diagnostics of record layout 4: round trip time, swing accuracy, sprint resets and hit distances. */
class TelemetryV5Test {
    private static final List<String> FIELDS = List.of("rtt_samples", "rtt_median_ms", "rtt_p95_ms", "rtt_jitter_ms",
            "swing_attacks", "swing_misses", "swing_accuracy", "sprint_reset_chances", "sprint_reset_hits",
            "sprint_reset_avg_ms", "distance_hits", "hit_distance_avg", "rewound_hits", "hit_distance_rewound_avg",
            "rewound_hits_beyond_reach", "asymmetry_hits", "distance_asymmetry_avg", "outranging_hits");
    private static final double NAN = Double.NaN;
    /** Measured on the server only. */
    private static final HitReach NEAR = new HitReach(2, NAN, NAN, 3, 3);

    private Arena arena = new Arena();

    /** A and B have traded one blow each, one tick ago. */
    private void begin() {
        arena.run(1).active(A, B).hit(A, B, 1).hit(B, A, 1).run(1);
    }

    private FightRecord finish() {
        arena.run(arena.config.combatTimeoutSeconds * 20 + 2);
        return arena.last();
    }

    private FightRecord.Participant a() {
        return arena.last(A);
    }

    private FightRecord.Participant b() {
        return arena.last(B);
    }

    private void rtt(UUID player, double... ms) {
        for (double m : ms) arena.sessions.onRtt(player, m);
    }

    private void rtt(int times, double ms) {
        for (int i = 0; i < times; i++) arena.sessions.onRtt(A, ms);
    }

    /** A direct melee hit, as the hooks report it. */
    private static void direct(Arena arena, UUID from, UUID to, double charge, boolean sprint, HitReach reach) {
        Hit hit = new Hit(from, to, 1, DamageKind.MELEE, SWORD, 0, 1, charge, sprint, false, false, 0, 0, false);
        arena.hit(hit);
        arena.sessions.onDirectHit(hit, reach);
    }

    private void direct(double charge, boolean sprint) {
        direct(arena, A, B, charge, sprint, NEAR);
    }

    private void direct(HitReach reach) {
        direct(arena, A, B, 1, false, reach);
    }

    // ---- Round trip time ----

    @Test
    void theRoundTripTimeOfAFight() {
        begin();
        rtt(A, 40, 60, 113, 101);
        rtt(B, 87.4);
        finish();
        assertEquals(4, a().rttSamples);
        assertEquals(75, a().rttMedianMs, "80.5 in steps of 25");
        assertEquals(125, a().rttP95Ms);
        assertEquals(30, a().rttJitterMs, "(20 + 53 + 12) / 3 in steps of 5");
        assertEquals(1, b().rttSamples);
        assertEquals(75, b().rttMedianMs);
        assertEquals(75, b().rttP95Ms);
        assertNull(b().rttJitterMs, "needs two samples");
    }

    @Test
    void noAnswersLeaveTheTimesOut() {
        begin();
        rtt(C, 50); // in no fight
        finish();
        assertEquals(0, a().rttSamples);
        assertNull(a().rttMedianMs);
        assertNull(a().rttP95Ms);
        assertNull(a().rttJitterMs);
    }

    @Test
    void thePercentileIsTheNearestRank() {
        begin();
        for (int i = 20; i > 0; i--) rtt(A, i * 25);
        finish();
        assertEquals(475, a().rttP95Ms, "the 19th of 20");
        assertEquals(275, a().rttMedianMs, "262.5");
    }

    @Test
    void onlyTheOldestSampleLeavesAFullBuffer() {
        begin();
        rtt(A, 100);
        rtt(2048, 200);
        rtt(2047, 100);
        finish();
        assertEquals(4096, a().rttSamples);
        assertEquals(150, a().rttMedianMs);

        arena = new Arena();
        begin();
        rtt(A, 100);
        rtt(2048, 200);
        rtt(2048, 100);
        finish();
        assertEquals(4097, a().rttSamples);
        assertEquals(150, a().rttMedianMs, "with the oldest it would be 100");
    }

    @Test
    void thePercentileForgetsTheOldestToo() {
        begin();
        rtt(205, 500);
        rtt(4096 - 205, 100);
        finish();
        assertEquals(500, a().rttP95Ms);

        arena = new Arena();
        begin();
        rtt(205, 500);
        rtt(4097 - 205, 100);
        finish();
        assertEquals(100, a().rttP95Ms);
        assertEquals(4097, a().rttSamples);
    }

    @Test
    void theJitterCoversTheWholeFight() {
        begin();
        rtt(A, 40_100);
        rtt(4096, 100);
        finish();
        assertEquals(100, a().rttP95Ms);
        assertEquals(10, a().rttJitterMs, "40000 / 4096, though that sample is gone");
    }

    /** A dies in one fight, starts another and brings the two together. */
    private void inTwoFights(Runnable first, Runnable second) {
        arena.run(1).active(A, B, C).hit(A, B, 1).hit(B, A, 1).hit(B, new UUID(0, 5), 1);
        first.run();
        arena.sessions.onDeath(A, B, List.of());
        arena.run(5).hit(A, C, 1);
        assertEquals(2, arena.sessions.sessions().size());
        second.run();
        arena.run(1).hit(A, B, 1);
        assertEquals(1, arena.sessions.sessions().size());
    }

    @Test
    void aMergeKeepsTheNewestSamples() {
        inTwoFights(() -> rtt(3000, 100), () -> rtt(3000, 200));
        finish();
        assertEquals(6000, a().rttSamples);
        assertEquals(200, a().rttMedianMs, "3000 of 200 and the last 1096 of 100");
    }

    /** As above, but the older fight is the one the player has joined last. */
    @Test
    void aMergeIntoTheLaterJoinedFight() {
        UUID d = new UUID(0, 4);
        arena.run(1).active(A, B, C, d).hit(B, d, 1).run(1).hit(A, C, 1).hit(C, A, 1)
                .hit(C, new UUID(0, 5), 1);
        rtt(3000, 100);
        arena.sessions.onDeath(A, C, List.of());
        arena.run(5).hit(A, B, 1);
        rtt(3000, 200);
        arena.run(1).hit(A, C, 1);
        assertEquals(1, arena.sessions.sessions().size());
        rtt(900, 200);
        finish();
        assertEquals(6900, a().rttSamples);
        assertEquals(200, a().rttMedianMs, "3900 of 200 and 196 of 100");
        assertEquals(200, a().rttP95Ms);
    }

    @Test
    void aMergeAddsNoJitterBetweenTheFights() {
        inTwoFights(() -> rtt(A, 100), () -> rtt(A, 500));
        rtt(A, 540);
        finish();
        assertEquals(3, a().rttSamples);
        assertEquals(40, a().rttJitterMs);
    }

    // ---- Swings ----

    @Test
    void attacksAndMisses() {
        begin();
        arena.sessions.onSwingAttack(A, B);
        arena.run(5);
        arena.sessions.onSwingMiss(A);
        arena.sessions.onSwingAttack(A, B);
        arena.run(5).hit(A, B, 1);
        finish();
        assertEquals(2, a().swingAttacks);
        assertEquals(1, a().swingMisses);
        assertEquals(0.667, a().swingAccuracy);
        assertEquals(0, b().swingAttacks);
        assertNull(b().swingAccuracy, "never swung");
    }

    @Test
    void onlyMissesAreAnAccuracyOfZero() {
        begin();
        arena.sessions.onSwingMiss(A);
        arena.hit(B, A, 1);
        finish();
        assertEquals(0, a().swingAccuracy);
    }

    @Test
    void swingsAfterTheLastBlowAreLeftOut() {
        begin();
        arena.sessions.onSwingAttack(A, B); // blocked or invulnerable: no blow of its own
        arena.sessions.onSwingMiss(A);
        finish();
        assertEquals(0, a().swingAttacks);
        assertEquals(0, a().swingMisses);
        assertNull(a().swingAccuracy);
    }

    @Test
    void aBlockedAttackIsAnAttack() {
        begin();
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD);
        arena.sessions.onSwingAttack(A, B);
        arena.run(10).hit(B, A, 1);
        finish();
        assertEquals(1, a().swingAttacks);
    }

    @Test
    void theKillingBlowIsAnAttack() {
        begin();
        arena.hit(A, B, 5);
        arena.sessions.onDeath(B, A, List.of());
        arena.sessions.onSwingAttack(A, B);
        arena.run(1);
        assertEquals(1, a().swingAttacks);
        assertEquals(1.0, a().swingAccuracy);
    }

    @Test
    void someoneOutsideTheFightIsNoTarget() {
        begin();
        arena.sessions.onSwingAttack(A, C);
        arena.sessions.onSwingAttack(C, A);
        arena.sessions.onSwingMiss(C);
        arena.hit(A, B, 1);
        finish();
        assertEquals(0, a().swingAttacks);
        assertNull(arena.last(C));
    }

    @Test
    void aMissCanBeTakenBack() {
        begin();
        arena.sessions.onSwingMiss(A);
        arena.run(1);
        arena.sessions.onSwingMiss(A);
        arena.sessions.onSwingMissTakenBack(A);
        arena.run(1).hit(A, B, 1); // commits the first
        arena.sessions.onSwingMiss(A); // counts at once, in the tick of a blow
        arena.sessions.onSwingMissTakenBack(A);
        finish();
        assertEquals(1, a().swingMisses);
    }

    @Test
    void nothingHereIsActivity() {
        arena.run(1).active(A).hit(A, B, 10).run(1);
        arena.sessions.onSwingAttack(B, A);
        arena.sessions.onSwingMiss(B);
        arena.sessions.onSwingMissTakenBack(B);
        arena.sessions.onSprintStart(B);
        rtt(B, 50);
        arena.run(1).hit(A, B, 10);
        finish();
        assertTrue(b().afk);
    }

    // ---- Sprint reset ----

    private void sprintResets(int chances, int hits, Integer avgMs) {
        finish();
        assertEquals(chances, a().sprintResetChances, "chances");
        assertEquals(hits, a().sprintResetHits, "hits");
        assertEquals(avgMs, a().sprintResetAvgMs, "time");
    }

    @Test
    void aResetSprint() {
        begin();
        direct(1, true);
        arena.run(4);
        arena.sessions.onSprintStart(A);
        arena.run(8);
        direct(1, true);
        arena.run(9);
        arena.sessions.onSprintStart(A);
        arena.run(3);
        direct(1, true);
        sprintResets(2, 2, 325);
        assertEquals(3, a().sprintHits);
    }

    @Test
    void aHeldSprintKeyResetsNothing() {
        begin();
        direct(1, true);
        arena.run(12);
        direct(1, false);
        arena.run(12);
        direct(1, false);
        sprintResets(2, 0, null);
    }

    @Test
    void theFirstSprintHitIsNoChance() {
        begin();
        direct(1, false);
        arena.sessions.onSprintStart(A);
        arena.run(12);
        direct(1, true);
        sprintResets(0, 0, null);
    }

    @Test
    void theStartAndTheHitInOneTick() {
        begin();
        direct(1, true);
        arena.run(12);
        arena.sessions.onSprintStart(A);
        direct(1, true);
        sprintResets(1, 1, 600);
    }

    @Test
    void theFirstOfTwoStartsCounts() {
        begin();
        direct(1, true);
        arena.run(3);
        arena.sessions.onSprintStart(A);
        arena.run(5);
        arena.sessions.onSprintStart(A);
        arena.run(5);
        direct(1, true);
        sprintResets(1, 1, 150);
    }

    /** Some mods let a player hit with a sprint nobody has announced. */
    @Test
    void aResetWithoutASeenStartHasNoTime() {
        begin();
        direct(1, true);
        arena.run(12);
        direct(1, true);
        sprintResets(1, 1, null);
    }

    @Test
    void aCritTakesTheHitBack() {
        begin();
        direct(1, true);
        arena.run(4);
        arena.sessions.onSprintStart(A);
        arena.run(8);
        direct(1, true);
        arena.sessions.onCrit(A, B);
        arena.run(12);
        direct(1, false); // the crit has disarmed it
        sprintResets(0, 0, null);
    }

    @Test
    void aCritOfAnotherTickTakesNothingBack() {
        begin();
        direct(1, true);
        arena.run(12);
        direct(1, false);
        arena.run(1);
        arena.sessions.onCrit(A, B);
        sprintResets(1, 0, null);
    }

    @Test
    void aWeakHitIsNoChance() {
        begin();
        direct(1, true);
        arena.run(5);
        direct(0.9, false);
        arena.run(5);
        direct(NAN, false);
        sprintResets(0, 0, null);
    }

    @Test
    void aLongPauseEndsTheSequence() {
        begin();
        direct(1, true);
        arena.run(60);
        direct(1, false);
        sprintResets(1, 0, null);

        arena = new Arena();
        begin();
        direct(1, true);
        arena.run(61);
        direct(1, false); // disarms
        arena.run(12);
        direct(1, false);
        sprintResets(0, 0, null);

        arena = new Arena();
        begin();
        direct(1, true);
        arena.run(61);
        direct(1, true); // starts a new one
        arena.run(12);
        direct(1, false);
        sprintResets(1, 0, null);
    }

    @Test
    void aSweepVictimInBetweenChangesNothing() {
        begin();
        arena.hit(A, C, 1);
        direct(1, true);
        arena.run(4);
        arena.sessions.onSprintStart(A);
        arena.run(4).swing(A, C, 1, 1); // only onHit: not the target of the attack
        arena.run(4);
        direct(1, true);
        sprintResets(1, 1, 200);
    }

    // ---- Distances ----

    @Test
    void averageDistances() {
        begin();
        direct(new HitReach(2, 2.5, 3.25, 3, 3));
        arena.run(12);
        direct(new HitReach(2.506, 3, 2.75, 3, 3));
        finish();
        assertEquals(2, a().distanceHits);
        assertEquals(2.25, a().hitDistanceAvg);
        assertEquals(2, a().rewoundHits);
        assertEquals(2.75, a().hitDistanceRewoundAvg);
        assertEquals(2, a().asymmetryHits);
        assertEquals(0.25, a().distanceAsymmetryAvg, "(0.75 - 0.25) / 2");
        assertEquals(0, b().distanceHits);
        assertNull(b().hitDistanceAvg);
    }

    @Test
    void whatIsUnknownIsLeftOut() {
        begin();
        direct(new HitReach(2, NAN, NAN, 3, 3));
        direct(new HitReach(2, 2.5, NAN, 3, 3));
        direct(new HitReach(2, NAN, 4, 3, 3));
        finish();
        assertEquals(3, a().distanceHits);
        assertEquals(1, a().rewoundHits);
        assertEquals(2.5, a().hitDistanceRewoundAvg);
        assertEquals(0, a().asymmetryHits);
        assertNull(a().distanceAsymmetryAvg);
        assertEquals(0, a().outrangingHits);
    }

    @Test
    void noRewoundHits() {
        begin();
        direct(NEAR);
        finish();
        assertEquals(0, a().rewoundHits);
        assertNull(a().hitDistanceRewoundAvg);
        assertEquals(0, a().rewoundHitsBeyondReach);
    }

    @Test
    void beyondReachAndOutranging() {
        begin();
        direct(new HitReach(3, 3.3, 3.3, 3, 3)); // both exactly at the limit
        direct(new HitReach(3, 3.31, 3.5, 3, 3)); // the model is off: says nothing about the victim
        direct(new HitReach(3, 3.2, 3.31, 3, 3)); // out of the victim's reach
        direct(new HitReach(3, 3.2, 3.31, 3, 4)); // who reaches further
        direct(new HitReach(4, 4.2, 4.5, 4, 3)); // the attacker reaches further
        finish();
        assertEquals(5, a().rewoundHits);
        assertEquals(1, a().rewoundHitsBeyondReach);
        assertEquals(2, a().outrangingHits);
    }

    // ---- Life cycle ----

    @Test
    void deathEndsTheSprintAndTheJitter() {
        arena.run(1).active(A, B, C).hit(B, C, 1).hit(C, B, 1);
        direct(1, true);
        rtt(A, 100);
        arena.sessions.onDeath(A, B, List.of());
        arena.run(12);
        direct(1, true); // back in the same fight
        rtt(A, 300);
        sprintResets(0, 0, null);
        assertEquals(2, a().rttSamples);
        assertNull(a().rttJitterMs);
    }

    @Test
    void quittingKeepsWhatWasMeasured() {
        begin();
        direct(1, true);
        arena.sessions.onSwingAttack(A, B);
        rtt(A, 50, 75);
        arena.quit(A, DisconnectReason.MANUAL).run(1);
        assertEquals(1, a().swingAttacks);
        assertEquals(2, a().rttSamples);
        assertEquals(1, a().distanceHits);
    }

    @Test
    void mergingTwoFightsKeepsTheValues() {
        HitReach known = new HitReach(3, 3.2, 3.4, 3, 3);
        inTwoFights(() -> {
            direct(arena, A, B, 1, true, known);
            direct(arena, A, B, 1, false, known);
            arena.sessions.onSwingAttack(A, B);
            arena.sessions.onSwingMiss(A);
        }, () -> {
            direct(arena, A, C, 1, true, known);
            arena.sessions.onSwingAttack(A, C);
            arena.run(3);
            arena.sessions.onSprintStart(A);
            arena.sessions.onSwingMiss(A); // held back until the merge
        });
        direct(1, true);
        finish();
        assertEquals(2, a().swingAttacks);
        assertEquals(2, a().swingMisses);
        assertEquals(2, a().sprintResetChances);
        assertEquals(1, a().sprintResetHits, "the running state came along");
        assertEquals(150, a().sprintResetAvgMs);
        assertEquals(4, a().distanceHits);
        assertEquals(3, a().rewoundHits);
        assertEquals(3, a().asymmetryHits);
        assertEquals(0.2, a().distanceAsymmetryAvg);
        assertEquals(3, a().outrangingHits);
    }

    @Test
    void writingARecordTwiceChangesNothing() {
        begin();
        measureEverything(arena);
        arena.run(1).hit(A, B, 1);
        finish();
        var state = arena.ended.get(0).participant(A);
        FightRecord.Participant first = new FightRecord.Participant();
        FightRecord.Participant second = new FightRecord.Participant();
        state.telemetry.writeTo(first, 0);
        state.telemetry.writeTo(second, 0);
        assertEquals(StorageManager.GSON.toJson(first), StorageManager.GSON.toJson(second));
        assertNotNull(first.sprintResetAvgMs);
    }

    // ---- Safety ----

    /** Every new event for both players, without a hit of its own: {@code onDirectHit} only adds to one. */
    private static void measureEverything(Arena arena) {
        for (UUID p : List.of(A, B)) {
            UUID other = p == A ? B : A;
            for (double ms : new double[]{40, 90, 60}) arena.sessions.onRtt(p, ms);
            Hit hit = new Hit(p, other, 1, DamageKind.MELEE, SWORD, 0, 1, 1, true, false, false, 0, 0, false);
            HitReach reach = new HitReach(2.5, 2.8, 3.4, 3, 3);
            arena.sessions.onDirectHit(hit, reach);
            arena.sessions.onSprintStart(p);
            arena.sessions.onDirectHit(hit, reach);
            arena.sessions.onSwingAttack(p, other);
            arena.sessions.onSwingMiss(p);
            arena.sessions.onSwingMiss(p);
            arena.sessions.onSwingMissTakenBack(p);
        }
    }

    /** Three short fights with every new event, or the same fights without them. */
    private static Arena scripted(boolean events) {
        Arena arena = new Arena();
        arena.gear.put(A, List.of(SWORD));
        arena.starts.put(A, new PlayerSnapshot("Alice", List.of(SWORD), null, 1, 30));
        arena.starts.put(B, new PlayerSnapshot("Bobby", List.of(SWORD), null, 1, 30));
        for (int fight = 0; fight < 3; fight++) {
            arena.run(1).active(A, B).swing(A, B, 3, 1).swing(B, A, 3, 0.8);
            if (events) measureEverything(arena);
            arena.run(20).swing(A, B, 3, 0.6);
            arena.sessions.onCrit(A, B);
            arena.sessions.onShieldHit(B, A, false, WeaponKind.SWORD);
            if (events) measureEverything(arena);
            arena.run(20).swing(B, A, 3, 1).swing(A, B, 1, 1).swing(A, B, 1, 1).swing(A, B, 1, 1);
            if (events) measureEverything(arena);
            arena.run(60).active(B).swing(A, B, 8, 1);
            arena.sessions.onDeath(B, A, List.of());
            if (events) arena.sessions.onSwingAttack(A, B);
            arena.run(1);
            arena.millis += 3_600_000;
        }
        return arena;
    }

    @Test
    void nothingTheRatingReadsChanges() {
        Arena with = scripted(true);
        Arena without = scripted(false);
        assertEquals(3, with.records.size());
        for (UUID p : List.of(A, B)) {
            assertEquals(StorageManager.GSON.toJson(without.profiles.get(p)), StorageManager.GSON.toJson(with.profiles.get(p)));
        }
        for (int i = 0; i < 3; i++) {
            for (UUID p : List.of(A, B)) {
                JsonObject a = StorageManager.GSON.toJsonTree(with.records.get(i).participant(p)).getAsJsonObject();
                JsonObject b = StorageManager.GSON.toJsonTree(without.records.get(i).participant(p)).getAsJsonObject();
                assertTrue(a.keySet().containsAll(FIELDS), "every new field is filled: " + a.keySet());
                FIELDS.forEach(f -> {
                    a.remove(f);
                    b.remove(f);
                });
                assertEquals(b, a);
            }
        }
    }

    @Test
    void onlyTheTelemetryAndTheRecordKnowTheFields() throws IOException {
        Path sources = Path.of("src/main/java/dev/pvpanalysis");
        List<String> names = new ArrayList<>(FIELDS);
        for (String field : FIELDS) {
            StringBuilder camel = new StringBuilder();
            for (String part : field.split("_")) {
                camel.append(camel.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
            names.add(camel.toString());
        }
        List<String> offenders = new ArrayList<>();
        int scanned = 0;
        for (String dir : List.of("core/rating", "core/review", "core/export", "network", "client", "mc/menu")) {
            try (Stream<Path> files = Files.walk(sources.resolve(dir))) {
                for (Path f : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                    scanned++;
                    String text = Files.readString(f);
                    names.stream().filter(text::contains).forEach(n -> offenders.add(f + ": " + n));
                }
            }
        }
        assertTrue(scanned > 10, "sources found");
        assertEquals(List.of(), offenders);
        String record = Files.readString(sources.resolve("core/model/FightRecord.java"));
        names.subList(FIELDS.size(), names.size()).forEach(n -> assertTrue(record.contains(" " + n + ";"), n));
    }

    @Test
    void olderLayoutsAreExportedWithoutTheNewKeys(@TempDir Path dir) throws Exception {
        String participant = "\"participants\":[{\"uuid\":\"" + A + "\",\"name\":\"p1\",\"outcome\":\"WIN\","
                + "\"damage_dealt\":20.0}]}";
        StringBuilder history = new StringBuilder();
        for (int schema = 1; schema <= 3; schema++) {
            history.append("{\"fight_id\":\"00000000-0000-0000-0000-00000000000").append(schema)
                    .append("\",\"timestamp\":170000000000").append(schema).append(',')
                    .append(schema == 1 ? "" : "\"schema_version\":" + schema + ",").append(participant).append('\n');
        }
        Files.writeString(dir.resolve("fights_history.jsonl"), history);
        Arena scripted = scripted(true);
        StorageManager storage = new StorageManager(dir);
        try {
            FightRecord old = storage.lastFight(A).join();
            assertEquals(3, old.schemaVersion);
            assertNull(old.participant(A).rttSamples);
            assertNull(old.participant(A).swingAttacks);
            storage.append(scripted.records.get(0));
            var metadata = DatasetExporter.metadata(new Environment("9", "fabric", "1", "1.21.1"), scripted.config,
                    scripted.millis);
            var export = storage.exportDataset(metadata, scripted.millis).join();
            assertTrue(Files.readString(dir.resolve("fights_history.jsonl")).startsWith(history.toString()),
                    "old lines are never rewritten");
            List<String> lines = Files.readAllLines(export.file());
            assertEquals(5, lines.size());
            assertEquals(5, JsonParser.parseString(lines.get(0)).getAsJsonObject().get("dataset_version").getAsInt());
            for (String line : lines.subList(1, 4)) {
                assertEquals(Set.of("uuid", "outcome", "damage_dealt"), JsonParser.parseString(line).getAsJsonObject()
                        .getAsJsonArray("participants").get(0).getAsJsonObject().keySet());
            }
            String text = Files.readString(export.file());
            assertFalse(text.matches("(?s).*[0-9a-f]{8}-[0-9a-f]{4}-.*"), "a uuid is left");
            assertFalse(text.contains("Alice") || text.contains("Bobby") || text.contains("\"name\""), "a name is left");
            JsonObject fight = JsonParser.parseString(lines.get(4)).getAsJsonObject();
            assertEquals(4, fight.get("schema_version").getAsInt());
            for (var element : fight.getAsJsonArray("participants")) {
                JsonObject p = element.getAsJsonObject();
                assertTrue(p.keySet().containsAll(FIELDS), p.keySet().toString());
                FIELDS.forEach(f -> assertTrue(p.getAsJsonPrimitive(f).isNumber(), f));
            }
        } finally {
            storage.close();
        }
    }

    /** A four second fight with every new event, won by A. */
    private static void fight(PvpAnalysis core, long tick, Runnable middle) {
        core.tick(tick);
        for (int blow = 0; blow < 3; blow++) {
            for (UUID p : List.of(A, B)) {
                UUID other = p == A ? B : A;
                core.sessions.onActivity(other);
                Hit hit = new Hit(p, other, 4, DamageKind.MELEE, SWORD, 0, 1, 1, true, false, false, 0, 0, false);
                core.sessions.onHit(hit);
                core.sessions.onDirectHit(hit, new HitReach(2.5, 2.8, 3.4, 3, 3));
                core.sessions.onSwingAttack(p, other);
                core.sessions.onSwingMiss(p);
                core.sessions.onSprintStart(p);
                core.sessions.onRtt(p, 60);
            }
            if (blow == 1) middle.run();
            for (int i = 0; i < 40; i++) core.tick(++tick);
        }
        core.sessions.onDeath(B, A, List.of());
        core.tick(++tick);
        assertFalse(core.sessions.isEngaged(A));
    }

    @Test
    void voidFightsAndSparsLeaveNothing(@TempDir Path dir) throws Exception {
        List<UUID> reports = new ArrayList<>();
        PvpAnalysis core = new PvpAnalysis(dir.resolve("config.json"), dir.resolve("data"), () -> 1_700_000_000_000L,
                id -> new PlayerSnapshot(id == A ? "Alice" : "Bobby", List.of()), id -> List.of(), new Notifier() {
            @Override
            public void message(UUID to, Msg text) {
            }

            @Override
            public void sparInvite(UUID to, String from) {
            }

            @Override
            public void sparReport(UUID to, SparReport report) {
                reports.add(to);
            }
        });
        try {
            fight(core, 0, () -> core.sessions.markVoid(A, VoidReason.EFFECT));
            assertNull(core.storage.lastFight(A).join());

            core.spars.request(A, "Alice", B, "Bobby");
            core.spars.accept(B, null);
            fight(core, 1000, () -> {
            });
            assertEquals(Set.of(A, B), Set.copyOf(reports));
            assertNull(core.storage.lastFight(A).join());
            assertNull(core.storage.profile(A));

            core.spars.clear();
            fight(core, 2000, () -> {
            });
            FightRecord.Participant a = core.storage.lastFight(A).join().participant(A);
            assertEquals(3, a.swingAttacks, "the same fight does count when it is rated");
        } finally {
            core.close();
        }
    }
}
