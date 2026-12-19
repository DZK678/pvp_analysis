package dev.pvpanalysis;

import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.reset.StatsReset;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.text.Msg;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code /pvp reset}: what is forgotten, what other players keep, and the backup of a full reset. */
class ResetTest {
    private static final Map<UUID, String> NAMES = Map.of(A, "Alice", B, "Bob", C, "Carl");
    private static final String ADMIN = "Admin";

    @TempDir
    Path dir;
    private long millis = 1_700_000_000_000L;
    private long tick;
    private PvpAnalysis core;
    private final Map<UUID, List<String>> chat = new HashMap<>();

    @BeforeEach
    void open() throws Exception {
        core = new PvpAnalysis(dir.resolve("config.json"), data(), () -> millis,
                id -> new PlayerSnapshot(NAMES.get(id), List.of()), id -> List.of(), new Notifier() {
            @Override
            public void message(UUID to, Msg text) {
                chat.computeIfAbsent(to, k -> new ArrayList<>()).add(text.english());
            }

            @Override
            public void sparInvite(UUID to, String from) {
            }

            @Override
            public void sparReport(UUID to, SparReport report) {
            }
        });
    }

    @AfterEach
    void close() {
        core.close();
    }

    private void restart() throws Exception {
        core.close();
        open();
    }

    private Path data() {
        return dir.resolve("data");
    }

    private void run(int ticks) {
        for (int i = 0; i < ticks; i++) {
            millis += 50;
            core.tick(++tick);
        }
    }

    private void hit(UUID from, UUID to, double amount) {
        core.sessions.onActivity(to);
        core.sessions.onHit(new Hit(from, to, amount, DamageKind.MELEE, Arena.SWORD, 0, 5));
    }

    private void brawl(UUID a, UUID b) {
        hit(a, b, 10);
        hit(b, a, 6);
        run(80);
        hit(a, b, 10);
    }

    private FightRecord duel(UUID winner, UUID loser) throws Exception {
        brawl(winner, loser);
        core.sessions.onDeath(loser, winner, List.of());
        run(1);
        return core.storage.lastFight(winner).get();
    }

    private PlayerProfile profile(UUID id) {
        return core.storage.profile(id);
    }

    private void resetAlice() {
        core.resets.resetPlayer(A, "Alice");
    }

    private void assertFresh(PlayerProfile p) {
        assertEquals(core.config.get().eloStart, p.elo);
        assertEquals(core.config.get().eloStart, p.peakElo);
        assertEquals(0, p.skill);
        assertEquals(0, p.validFights + p.repeatFights + p.wins + p.losses + p.draws + p.combatLogs);
        assertTrue(p.samples.isEmpty() && p.techniqueTotals.isEmpty() && p.opponentCooldowns.isEmpty());
        assertEquals(PvpTier.UNRANKED, core.tier(p));
    }

    // ---- One player ----

    @Test
    void resetPlayerStartsOverAndStaysResetAfterARestart() throws Exception {
        duel(A, B);
        assertTrue(profile(A).elo > 1000 && profile(A).wins == 1);

        resetAlice();
        assertFresh(profile(A));
        restart();
        assertFresh(profile(A));
        assertEquals(millis, profile(A).resetAt);
    }

    @Test
    void offlinePlayerIsFoundByNameOrUuid() throws Exception {
        duel(A, B);
        restart();
        assertEquals(A, core.storage.find("alice").uuid);
        assertEquals(B, core.storage.find(B.toString()).uuid);
        assertNull(core.storage.find("nobody"));
        assertNull(core.storage.find(C.toString()));
    }

    @Test
    void aResetPlayerIsStillPreferredOverAnOldOwnerOfTheName() throws Exception {
        duel(A, B);
        core.storage.save(core.storage.getOrCreate(C, "Alice", 1000));
        profile(C).lastFightAt = 5;
        resetAlice();
        assertEquals(A, core.storage.find("Alice").uuid);
    }

    @Test
    void playerIsToldEvenWithSilentTracking() {
        assertTrue(core.config.get().silentTracking);
        resetAlice();
        assertEquals(List.of("An admin has reset your PvP statistics"), chat.get(A));
        assertNull(chat.get(B));
    }

    @Test
    void opponentsKeepTheirStatisticsAndHistory() throws Exception {
        FightRecord fight = duel(A, B);
        double elo = profile(B).elo;
        resetAlice();
        assertEquals(elo, profile(B).elo);
        assertEquals(1, profile(B).losses);
        assertEquals(fight.fightId, core.storage.lastFight(B).get().fightId);
    }

    @Test
    void ownHistoryStartsAtTheReset() throws Exception {
        duel(A, B);
        resetAlice();
        assertNull(core.storage.lastFight(A).get());
        assertTrue(core.storage.fightsSince(A, 0).get().isEmpty());

        run(1);
        FightRecord after = duel(A, C);
        assertEquals(after.fightId, core.storage.lastFight(A).get().fightId);
        assertEquals(1, core.storage.fightsSince(A, 0).get().size());
        restart();
        assertEquals(1, core.storage.fightsSince(A, 0).get().size(), "also after a restart");
    }

    @Test
    void cooldownsAreForgottenOnBothSides() throws Exception {
        duel(A, B);
        duel(C, B);
        assertTrue(duel(A, B).participant(A).repeatOpponent, "on cooldown without a reset");

        resetAlice();
        assertEquals(java.util.Set.of(C), profile(B).opponentCooldowns.keySet(), "others stay on cooldown");
        restart();
        assertEquals(java.util.Set.of(C), profile(B).opponentCooldowns.keySet(), "saved");
        FightRecord f = duel(A, B);
        assertFalse(f.participant(A).repeatOpponent || f.participant(B).repeatOpponent);
        assertTrue(profile(A).elo > 1000, "the win is rated again");
    }

    @Test
    void runningFightIsDropped() throws Exception {
        brawl(A, B);
        resetAlice();
        assertFalse(core.sessions.isEngaged(A) || core.sessions.isEngaged(B));
        core.sessions.onDeath(B, A, List.of());
        run(1200);
        assertFresh(profile(A));
        assertNull(profile(B));
        assertNull(core.storage.lastFight(B).get());
    }

    @Test
    void fightIsDroppedEvenAfterThePlayerDiedInIt() {
        brawl(A, B);
        hit(C, B, 5);
        core.sessions.onDeath(A, B, List.of());
        assertFalse(core.sessions.isEngaged(A));
        resetAlice();
        run(1200);
        assertFresh(profile(A));
    }

    @Test
    void fightsOfOthersGoOn() throws Exception {
        brawl(B, C);
        resetAlice();
        assertTrue(core.sessions.isInCombat(B));
        core.sessions.onDeath(C, B, List.of());
        run(1);
        assertEquals(1, profile(B).wins);
    }

    @Test
    void opponentsAreToldAboutADroppedFightUnlessSilent() {
        assertNull(core.setConfig("silentTracking", "false"));
        brawl(A, B);
        resetAlice();
        assertTrue(chat.get(B).contains("This fight won't be counted: an admin has reset statistics"));
    }

    @Test
    void sparAndRequestsEnd() {
        assertNull(core.spars.request(A, "Alice", B, "Bob"));
        assertNull(core.spars.accept(B, null));
        hit(A, B, 5);
        resetAlice();
        assertNull(core.spars.current(B));
        assertFalse(core.sessions.isEngaged(A));

        assertNull(core.spars.request(C, "Carl", A, "Alice"));
        resetAlice();
        assertTrue(core.spars.incoming(A).isEmpty());
    }

    // ---- Everyone ----

    @Test
    void resetOfEveryoneNeedsAConfirmationByTheSameAdmin() throws Exception {
        duel(A, B);
        assertNull(core.resets.confirmAll(ADMIN), "nothing was asked for");
        assertEquals(2, core.resets.requestAll(ADMIN));
        assertNotNull(profile(A), "asking changes nothing");
        assertNull(core.resets.confirmAll("Other"));
        assertNotNull(profile(A));

        StatsReset.Summary done = core.resets.confirmAll(ADMIN);
        assertEquals(2, done.profiles());
        assertTrue(core.storage.profiles().isEmpty());
        assertNull(core.resets.confirmAll(ADMIN), "a confirmation works once");
    }

    @Test
    void confirmationRunsOutAfterThirtySeconds() throws Exception {
        duel(A, B);
        core.resets.requestAll(ADMIN);
        millis += 30_000;
        assertNull(core.resets.confirmAll(ADMIN));
        assertEquals(2, core.storage.profiles().size());

        core.resets.requestAll(ADMIN);
        millis += 29_999;
        assertNotNull(core.resets.confirmAll(ADMIN));
    }

    private StatsReset.Summary resetAll() throws IOException {
        core.resets.requestAll(ADMIN);
        return core.resets.confirmAll(ADMIN);
    }

    @Test
    void backupHoldsEverythingIncludingQueuedWrites() throws Exception {
        brawl(A, B);
        core.sessions.onDeath(B, A, List.of());
        run(1); // the writes of this fight may still be queued
        Path backup = resetAll().backup();

        assertEquals(data().resolve("backups"), backup.getParent());
        assertTrue(backup.getFileName().toString().matches("reset-\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d"),
                backup.toString());
        assertTrue(Files.readString(backup.resolve("players/" + A + ".json")).contains("\"wins\": 1"));
        assertTrue(Files.exists(backup.resolve("players/" + B + ".json")));
        assertEquals(1, Files.readAllLines(backup.resolve("fights_history.jsonl")).size());

        restart();
        assertTrue(core.storage.profiles().isEmpty(), "nothing comes back");
        assertNull(core.storage.lastFight(A).get());
    }

    @Test
    void trackingGoesOnAfterAFullReset() throws Exception {
        duel(A, B);
        resetAll();
        FightRecord f = duel(A, B);
        assertFalse(f.participant(A).repeatOpponent, "cooldowns are gone");
        restart();
        assertEquals(1, profile(A).wins);
        assertEquals(1, core.storage.fightsSince(A, 0).get().size());
    }

    @Test
    void fullResetDropsFightsAndSpars() throws Exception {
        assertNull(core.spars.request(A, "Alice", B, "Bob"));
        assertNull(core.spars.accept(B, null));
        brawl(A, C);
        resetAll();
        assertTrue(core.sessions.sessions().isEmpty());
        assertFalse(core.sessions.isEngaged(A));
        assertNull(core.spars.current(A));
        run(1200);
        assertTrue(core.storage.profiles().isEmpty());
    }

    @Test
    void twoResetsInOneSecondGetTheirOwnBackups() throws Exception {
        duel(A, B);
        Path first = resetAll().backup();
        Path second = resetAll().backup();
        assertFalse(first.equals(second));
        assertTrue(Files.exists(first.resolve("players/" + A + ".json")));
    }

    @Test
    void failedBackupChangesNothing() throws Exception {
        duel(A, B);
        core.storage.lastFight(A).get();
        Files.writeString(data().resolve("backups"), "not a folder");
        core.resets.requestAll(ADMIN);
        hit(A, B, 3);
        assertThrows(IOException.class, () -> core.resets.confirmAll(ADMIN));
        assertEquals(1, profile(A).wins);
        assertTrue(core.sessions.isEngaged(A));
        assertNotNull(core.storage.lastFight(A).get());
        try (Stream<Path> files = Files.list(data().resolve("players"))) {
            assertEquals(2, files.count());
        }
    }
}
