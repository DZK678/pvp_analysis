package dev.pvpanalysis;

import com.sun.net.httpserver.HttpServer;
import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.text.Msg;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code /pvp spar}: consent, its life cycle, and fights that are analysed but leave no trace. */
class SparTest {
    private static final UUID D = new UUID(0, 4);
    private static final Map<UUID, String> NAMES = Map.of(A, "Alice", B, "Bob", C, "Carl", D, "Dave");

    @TempDir
    Path dir;
    private long millis = 1_700_000_000_000L;
    private long tick;
    private PvpAnalysis core;
    private final Map<UUID, List<String>> chat = new HashMap<>();
    private final Map<UUID, List<String>> invites = new HashMap<>();
    private final List<UUID> killed = new ArrayList<>();
    private final Map<UUID, SparReport> reports = new HashMap<>();

    @BeforeEach
    void open() throws Exception {
        core = new PvpAnalysis(dir.resolve("config.json"), dir.resolve("data"), () -> millis,
                id -> new PlayerSnapshot(NAMES.get(id), List.of()), id -> {
            killed.add(id);
            return List.of();
        }, new Notifier() {
            @Override
            public void message(UUID to, Msg text) {
                chat.computeIfAbsent(to, k -> new ArrayList<>()).add(text.english());
            }

            @Override
            public void sparInvite(UUID to, String from) {
                invites.computeIfAbsent(to, k -> new ArrayList<>()).add(from);
            }

            @Override
            public void sparReport(UUID to, SparReport report) {
                assertNull(reports.put(to, report), "one report per player");
            }
        });
    }

    private Msg request(UUID from, UUID to) {
        return core.spars.request(from, NAMES.get(from), to, NAMES.get(to));
    }

    private void spar(UUID a, UUID b) {
        assertNull(request(a, b));
        assertNull(core.spars.accept(b, null));
        assertTrue(core.spars.areSparring(a, b));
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

    /** A wins a four second fight. */
    private void duel() {
        hit(A, B, 10);
        hit(B, A, 6);
        run(80);
        hit(A, B, 10);
        core.sessions.onDeath(B, A, List.of());
        run(1);
    }

    private boolean told(UUID player, String part) {
        return chat.getOrDefault(player, List.of()).stream().anyMatch(m -> m.contains(part));
    }

    private List<String> history() throws Exception {
        core.storage.lastFight(A).get(); // waits for the writes
        Path file = dir.resolve("data/fights_history.jsonl");
        return Files.exists(file) ? Files.readAllLines(file) : List.of();
    }

    // ---- Requests ----

    @Test
    void acceptingARequestStartsTheSparForBoth() {
        assertNull(request(A, B));
        assertEquals(List.of("Alice"), invites.get(B));
        assertFalse(core.spars.areSparring(A, B), "a request alone changes nothing");

        assertNull(core.spars.accept(B, "alice"));
        assertTrue(core.spars.areSparring(A, B) && core.spars.areSparring(B, A));
        assertEquals("Bob", core.spars.current(A).partnerName(A));
        assertEquals(1800, core.spars.secondsLeft(core.spars.current(A)));
        assertTrue(told(A, "Spar with Bob started") && told(B, "Spar with Alice started"));
        assertTrue(core.spars.incoming(B).isEmpty(), "the request is used up");
    }

    @Test
    void askingBackAccepts() {
        assertNull(request(A, B));
        assertNull(request(B, A));
        assertTrue(core.spars.areSparring(A, B));
        assertNull(invites.get(A), "no second request is sent");
    }

    @Test
    void decliningTellsTheOther() {
        request(A, B);
        assertNull(core.spars.decline(B, null));
        assertTrue(told(A, "Bob declined"));
        assertNotNull(core.spars.accept(B, null), "nothing left to accept");
        assertFalse(core.spars.areSparring(A, B));
    }

    @Test
    void severalRequestsNeedAName() {
        request(A, C);
        request(B, C);
        Msg error = core.spars.accept(C, null);
        assertTrue(error.english().contains("Alice, Bob"), error.english());
        assertNotNull(core.spars.accept(C, "Nobody"));
        assertNull(core.spars.accept(C, "Bob"));
        assertTrue(core.spars.areSparring(B, C));
        assertTrue(core.spars.incoming(C).isEmpty(), "a player has one spar at a time");
        assertTrue(told(A, "request to Carl is no longer active"));
    }

    @Test
    void pointlessRequestsAreRefused() {
        assertNotNull(request(A, A));
        assertNull(request(A, B));
        assertNotNull(request(A, B), "already asked");
        assertEquals(1, invites.get(B).size());
        core.spars.accept(B, null);
        assertNotNull(request(A, B), "already sparring");
        assertNotNull(request(A, C), "one spar at a time");
        assertNotNull(request(C, A), "the other is sparring");
    }

    @Test
    void offEndsTheSparForBoth() {
        assertNotNull(core.spars.off(A), "nothing to end");
        spar(A, B);
        assertNull(core.spars.off(B));
        assertNull(core.spars.current(A));
        assertTrue(told(A, "Spar with Bob is over") && told(B, "Spar with Alice is over"));
    }

    // ---- Abuse ----

    @Test
    void nothingChangesWhileEitherPlayerFights() {
        request(A, B);
        hit(C, B, 2);
        assertNotNull(core.spars.accept(B, null));
        assertNotNull(request(A, C), "C is in a fight");
        assertNotNull(request(C, A), "C is in a fight");
        assertNotNull(request(B, A), "asking back is accepting");
        assertNull(core.spars.current(A));
        assertEquals(1, core.spars.incoming(B).size(), "the request survives the fight");
    }

    @Test
    void sparCannotBeSwitchedOffMidFight() {
        spar(A, B);
        hit(C, A, 2);
        assertNotNull(core.spars.off(A));
        assertNotNull(core.spars.off(B), "the partner is in a fight");
        assertTrue(core.spars.areSparring(A, B));
    }

    @Test
    void aFightIsLockedUntilItsSessionCloses() {
        spar(A, B);
        hit(A, B, 10);
        run(25 * 20 + 1); // the tag has run out, the session closes on the next tick
        assertEquals(1, core.sessions.sessions().size());
        assertNotNull(core.spars.off(A));
        run(1);
        assertNull(core.spars.off(A));
    }

    // ---- Life cycle ----

    @Test
    void requestsExpire() {
        request(A, B);
        run(59 * 20);
        assertEquals(1, core.spars.incoming(B).size());
        run(21);
        assertTrue(core.spars.incoming(B).isEmpty());
        assertTrue(told(A, "request to Bob is no longer active"));
        assertNotNull(core.spars.accept(B, null));
    }

    @Test
    void sparExpires() {
        assertNull(core.setConfig("sparDurationMinutes", "1"));
        spar(A, B);
        run(1199);
        assertTrue(core.spars.areSparring(A, B));
        run(1);
        assertFalse(core.spars.areSparring(A, B));
        assertTrue(told(A, "Spar with Bob is over") && told(B, "Spar with Alice is over"));
    }

    @Test
    void aFightThatOutlivesTheSparStaysASpar() throws Exception {
        core.setConfig("sparDurationMinutes", "1");
        spar(A, B);
        run(1180);
        duel();
        assertNull(core.spars.current(A), "expired during the fight");
        assertEquals(2, reports.size());
        assertEquals(0, history().size());
    }

    @Test
    void quittingEndsTheSparAndTellsThePartner() {
        spar(A, B);
        core.spars.onQuit(A);
        assertNull(core.spars.current(B));
        assertTrue(told(B, "Spar with Alice is over"));
    }

    @Test
    void quittingDropsRequestsBothWays() {
        request(A, B);
        request(C, A);
        core.spars.onQuit(A);
        assertTrue(core.spars.incoming(B).isEmpty() && core.spars.incoming(A).isEmpty());
        assertTrue(told(C, "request to Alice is no longer active"));
    }

    @Test
    void closingClearsEverything() {
        spar(A, B);
        core.close();
        assertNull(core.spars.current(A));
    }

    @Test
    void disablingItEndsRunningSpars() {
        spar(A, B);
        assertNull(core.setConfig("sparEnabled", "false"));
        assertFalse(core.spars.areSparring(A, B), "at once");
        run(1);
        assertTrue(told(A, "Spar with Bob is over"));
        assertNotNull(request(A, B));
    }

    @Test
    void limitsAreValidated() {
        assertNotNull(core.setConfig("sparDurationMinutes", "0"));
        assertNotNull(core.setConfig("sparInviteTimeoutSeconds", "0"));
    }

    // ---- Fights ----

    @Test
    void aSparLeavesNoTraceInProfilesHistoryOrWebhook() throws Exception {
        AtomicInteger posts = new AtomicInteger();
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        http.createContext("/", x -> {
            posts.incrementAndGet();
            x.sendResponseHeaders(200, -1);
            x.close();
        });
        http.start();
        try {
            core.setConfig("webhook.url", "http://127.0.0.1:" + http.getAddress().getPort() + "/");
            duel(); // a rated fight first, so that there are profiles to damage
            core.setConfig("webhook.enabled", "true");
            String a = json(A);
            String b = json(B);
            int before = history().size();
            spar(A, B);
            duel();
            assertEquals(a, json(A));
            assertEquals(b, json(B));
            assertEquals(before, history().size());
            Thread.sleep(300);
            assertEquals(0, posts.get());
        } finally {
            http.stop(0);
        }
    }

    private String json(UUID id) {
        return StorageManager.GSON.toJson(core.storage.profile(id));
    }

    @Test
    void aSparCreatesNoProfiles() {
        spar(A, B);
        duel();
        assertNull(core.storage.profile(A));
        assertTrue(core.storage.profiles().isEmpty());
    }

    @Test
    void aSparDoesNotStartTheAntiFarmCooldown() {
        spar(A, B);
        duel();
        core.spars.off(A);
        duel();
        PlayerProfile a = core.storage.profile(A);
        assertEquals(1, a.wins);
        assertEquals(0, a.repeatFights);
        assertTrue(a.elo > 1000);
    }

    @Test
    void bothGetAFullReportDespiteSilentTracking() {
        assertTrue(core.config.get().silentTracking);
        spar(A, B);
        core.sessions.onDebuffSplash(A, 1, 0); // before the fight: not counted
        hit(A, B, 10);
        core.sessions.onDebuffSplash(A, 1, 0);
        core.sessions.onDebuffSplash(A, 0, 0);
        duel();
        SparReport win = reports.get(A);
        SparReport loss = reports.get(B);
        assertTrue(win.skill() > loss.skill() && loss.skill() > 0 && win.skill() <= 1000);
        String text = win.header().english() + "\n" + win.lines().stream()
                .map(l -> l.label().english() + ": " + l.value().english()).collect(Collectors.joining("\n"));
        for (String part : List.of("SPAR", "Bob", "Result: win", "Damage: 30 dealt / 6 taken", "Hits: ", "Armor wear: ",
                "Debuff potions: 2 thrown, 1 missed, 0 hit the thrower", "Skill for this fight: ")) {
            assertTrue(text.contains(part), part + " in " + text);
        }
        assertFalse(text.contains("Elo"), text);
        assertFalse(loss.advice().isEmpty(), "the loser gets tips");
        assertTrue(loss.advice().stream().noneMatch(m -> m.english().contains("to get a tier")), "not about ranking up");
    }

    @Test
    void aThirdPlayerMakesTheFightRated() throws Exception {
        spar(A, B);
        hit(A, B, 10);
        hit(B, A, 6);
        hit(C, B, 1);
        assertTrue(told(A, "Carl") && told(B, "Carl"), "both learn at once that it counts");
        run(80);
        hit(A, B, 10);
        core.sessions.onDeath(B, A, List.of());
        run(30 * 20);
        assertTrue(reports.isEmpty());
        assertEquals(1, history().size());
        assertTrue(core.storage.profile(A).elo > 1000);
        assertTrue(core.spars.areSparring(A, B), "the spar itself goes on");
    }

    @Test
    void mergingIntoAnotherFightMakesItRated() throws Exception {
        spar(A, B);
        hit(C, A, 1); // C and A fight first; B joining is a fight of three
        hit(A, B, 10);
        run(26 * 20);
        assertTrue(reports.isEmpty());
        assertEquals(1, history().size());
    }

    @Test
    void twoFightsThatMeetBecomeRated() throws Exception {
        spar(A, B);
        hit(A, B, 10);
        run(1);
        hit(C, D, 5);
        hit(C, A, 5);
        run(26 * 20);
        assertTrue(reports.isEmpty());
        assertEquals(1, history().size());
    }

    @Test
    void fightsWithOthersAreRatedDuringASpar() throws Exception {
        spar(B, C);
        duel();
        assertTrue(reports.isEmpty());
        assertEquals(1, history().size());
    }

    @Test
    void leavingMidSparCostsNothing() throws Exception {
        spar(A, B);
        hit(A, B, 10);
        hit(B, A, 10);
        run(80);
        core.sessions.onQuit(B, DisconnectReason.MANUAL);
        core.spars.onQuit(B);
        run(1);
        assertNotNull(reports.get(A));
        assertEquals(0, history().size());
        assertTrue(core.storage.profiles().isEmpty());
    }

    @Test
    void leavingASparNeverKills() {
        core.setConfig("killOnCombatLog", "true");
        spar(A, B);
        hit(A, B, 10);
        hit(B, A, 10);
        core.sessions.onQuit(B, DisconnectReason.MANUAL);
        assertTrue(killed.isEmpty());
        run(1);

        hit(A, C, 10);
        hit(C, A, 10);
        core.sessions.onQuit(C, DisconnectReason.MANUAL);
        assertEquals(List.of(C), killed, "a rated fight still does");
    }

    @Test
    void notComingBackToASparNeverKills() {
        core.setConfig("killOnCombatLog", "true");
        spar(A, B);
        hit(A, B, 10);
        hit(B, A, 10);
        core.sessions.onQuit(B, DisconnectReason.TIMEOUT);
        run(46 * 20);
        assertNotNull(reports.get(A), "the fight is over");
        assertTrue(killed.isEmpty());
    }

    @Test
    void leavingASparThatBecameRatedKills() {
        core.setConfig("killOnCombatLog", "true");
        spar(A, B);
        hit(A, B, 10);
        hit(B, A, 10);
        hit(C, A, 1);
        core.sessions.onQuit(B, DisconnectReason.MANUAL);
        assertEquals(List.of(B), killed);
    }
}
