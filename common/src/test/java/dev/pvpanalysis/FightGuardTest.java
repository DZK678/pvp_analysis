package dev.pvpanalysis;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import dev.pvpanalysis.core.export.DatasetExporter;
import dev.pvpanalysis.core.config.ConfigManager;
import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.OpGearRule;
import dev.pvpanalysis.core.combat.VoidReason;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.Loadout;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.text.Msg;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** OP gear, {@code /kill} and game modes: what makes a fight void, and that a void fight leaves no trace. */
class FightGuardTest {
    private static final UUID D = new UUID(0, 4);
    private static final Map<UUID, String> NAMES = Map.of(A, "Alice", B, "Bob", C, "Carl", D, "Dave");

    @TempDir
    Path dir;
    private long millis = 1_700_000_000_000L;
    private long tick;
    private PvpAnalysis core;
    private final Map<UUID, List<String>> chat = new HashMap<>();
    private int reports;

    @BeforeEach
    void open() throws Exception {
        core = new PvpAnalysis(dir.resolve("config.json"), dir.resolve("data"), () -> millis,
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
                reports++;
            }
        });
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

    /** Four seconds of an even fight; what comes next decides it. */
    private void fight() {
        hit(A, B, 10);
        hit(B, A, 6);
        run(80);
        hit(A, B, 10);
    }

    private void winAgainstB() {
        core.sessions.onDeath(B, A, List.of());
        run(1);
    }

    private List<String> history() throws Exception {
        core.storage.lastFight(A).get(); // waits for the writes
        Path file = dir.resolve("data/fights_history.jsonl");
        return Files.exists(file) ? Files.readAllLines(file) : List.of();
    }

    private void assertNoTrace() throws Exception {
        assertEquals(List.of(), history());
        assertTrue(core.storage.profiles().isEmpty(), "no profile: no Elo, Skill, W/L/D or cooldown");
        assertTrue(core.sessions.sessions().isEmpty());
        for (UUID id : List.of(A, B, C)) assertFalse(core.sessions.isEngaged(id));
    }

    private boolean told(UUID player, String part) {
        return chat.getOrDefault(player, List.of()).stream().anyMatch(m -> m.contains(part));
    }

    // ---- The rule ----

    private static final List<Loadout.Enchant> NONE = List.of();

    private static VoidReason check(Loadout loadout) {
        return OpGearRule.check(loadout, new PvpConfig());
    }

    private static Loadout enchanted(String id, int level, int max) {
        return new Loadout(List.of(new Loadout.Enchant(id, level, max)), 6, 20, 0, Map.of());
    }

    private static Loadout effect(String id, int level) {
        return new Loadout(NONE, 1, 20, 0, Map.of("minecraft:" + id, level));
    }

    @Test
    void enchantmentsAboveTheirMaximumAreOpGear() {
        assertNull(check(enchanted("minecraft:density", 5, 5)), "a vanilla Density V mace");
        assertEquals(VoidReason.ENCHANTMENT, check(enchanted("minecraft:density", 6, 5)));
        assertEquals(VoidReason.ENCHANTMENT, check(enchanted("minecraft:mending", 2, 1)));
    }

    @Test
    void weaponDamageAboveTheLimitIsOpGear() {
        for (double vanilla : new double[]{1, 6, 10, 15}) {
            assertNull(check(new Loadout(NONE, vanilla, 20, 0, Map.of())), "damage " + vanilla);
        }
        Loadout custom = new Loadout(NONE, 15.5, 20, 0, Map.of());
        assertEquals(VoidReason.WEAPON_DAMAGE, check(custom));
        PvpConfig c = new PvpConfig();
        c.maxWeaponAttackDamage = 16;
        assertNull(OpGearRule.check(custom, c));
    }

    @Test
    void changedPlayerAttributesAreOpGear() {
        assertEquals(VoidReason.ATTRIBUTE, check(new Loadout(NONE, 1, 21, 0, Map.of())), "max_health");
        assertNull(check(new Loadout(NONE, 1, 10, 0, Map.of())), "less health is no advantage");
        assertEquals(VoidReason.ATTRIBUTE, check(new Loadout(NONE, 6, 20, 0.5, Map.of())), "attack_damage");
        assertEquals(VoidReason.ATTRIBUTE, check(new Loadout(NONE, 6, 20, -0.5, Map.of())), "attack_damage");
    }

    @Test
    void strongestVanillaEffectsAreAllowedAndAnythingAboveIsNot() {
        // Turtle Master gives Resistance IV, an enchanted golden apple Absorption IV
        Map<String, Integer> strongest = Map.of("strength", 2, "resistance", 4, "absorption", 4,
                "instant_damage", 2, "regeneration", 2);
        strongest.forEach((id, level) -> {
            assertNull(check(effect(id, level)), id + " " + level);
            assertEquals(VoidReason.EFFECT, check(effect(id, level + 1)), id + " " + (level + 1));
        });
        assertNull(check(effect("speed", 10)), "effects that are not listed");
    }

    @Test
    void theRuleCanBeTurnedOff() {
        PvpConfig c = new PvpConfig();
        c.ignoreOpGear = false;
        assertNull(OpGearRule.check(new Loadout(List.of(new Loadout.Enchant("minecraft:sharpness", 255, 5)),
                1000, 1024, 100, Map.of("minecraft:strength", 100)), c));
    }

    @Test
    void settingsAreLiveAndChecked() {
        assertNull(core.setConfig("ignoreOpGear", "false"));
        assertFalse(core.config.get().ignoreOpGear);
        assertNull(core.setConfig("maxWeaponAttackDamage", "20.5"));
        assertEquals(20.5, core.config.get().maxWeaponAttackDamage);
        assertNotNull(core.setConfig("maxWeaponAttackDamage", "0"), "would void every fight");
        assertNotNull(core.setConfig("maxWeaponAttackDamage", "NaN"));
    }

    // ---- Fake players ----

    @Test
    void fakePlayersAreIgnoredByDefaultAndTheSettingPersists() throws Exception {
        assertTrue(new PvpConfig().ignoreFakePlayers);
        assertNull(core.setConfig("ignoreFakePlayers", "false"));
        assertFalse(core.config.get().ignoreFakePlayers);
        ConfigManager reloaded = new ConfigManager(dir.resolve("config.json"));
        reloaded.load();
        assertFalse(reloaded.get().ignoreFakePlayers);
    }

    @Test
    void aConfigFileWithoutFakePlayersGetsTheDefault() throws Exception {
        Path file = dir.resolve("old.json");
        Files.writeString(file, "{\"configVersion\":1,\"ignoreOpGear\":false}");
        ConfigManager loaded = new ConfigManager(file);
        loaded.load();
        assertTrue(loaded.get().ignoreFakePlayers);
        assertTrue(Files.readString(file).contains("\"ignoreFakePlayers\": true"));
    }

    @Test
    void fakePlayersSettingChangesTheBalanceHash() {
        PvpConfig off = new PvpConfig();
        off.ignoreFakePlayers = false;
        assertNotEquals(DatasetExporter.balanceHash(new PvpConfig()), DatasetExporter.balanceHash(off));
    }

    // ---- OP gear: the fight goes on but never counts ----

    @Test
    void anUntouchedFightIsRated() throws Exception {
        fight();
        winAgainstB();
        assertEquals(1, history().size());
    }

    @Test
    void aFightWithOpGearLeavesNoTrace() throws Exception {
        fight();
        core.sessions.markVoid(B, VoidReason.ENCHANTMENT);
        winAgainstB();
        assertNoTrace();
    }

    @Test
    void puttingTheGearAwayDoesNotSaveTheFight() throws Exception {
        hit(A, B, 10);
        core.sessions.markVoid(A, VoidReason.WEAPON_DAMAGE);
        assertTrue(core.sessions.isInCombat(A), "still the same fight");
        assertTrue(core.sessions.isVoid(A) && core.sessions.isVoid(B));
        run(1);
        fight();
        winAgainstB();
        assertNoTrace();
    }

    @Test
    void theNextFightIsRatedAgain() throws Exception {
        fight();
        core.sessions.markVoid(A, VoidReason.EFFECT);
        winAgainstB();
        fight();
        winAgainstB();
        assertEquals(1, history().size());
        assertTrue(core.storage.profile(A).elo > 1000, "the void fight started no cooldown");
    }

    @Test
    void leavingAVoidFightCostsNothing() throws Exception {
        fight();
        core.sessions.markVoid(A, VoidReason.ATTRIBUTE);
        core.sessions.onQuit(B, DisconnectReason.MANUAL);
        run(1);
        assertNoTrace();
    }

    @Test
    void aMergedFightStaysVoid() throws Exception {
        hit(A, B, 10);
        run(1);
        hit(C, D, 10);
        core.sessions.markVoid(C, VoidReason.EFFECT);
        assertFalse(core.sessions.isVoid(A));
        hit(C, A, 2); // the older, clean fight absorbs the void one
        assertEquals(1, core.sessions.sessions().size());
        assertTrue(core.sessions.isVoid(B));
    }

    @Test
    void markingSomeoneOutsideAFightDoesNothing() throws Exception {
        core.sessions.markVoid(C, VoidReason.EFFECT);
        assertFalse(core.sessions.isVoid(C));
        fight();
        winAgainstB();
        assertEquals(1, history().size());
    }

    // ---- /kill and game modes: the fight ends at once ----

    @Test
    void aCommandKillCancelsTheFightForEveryone() throws Exception {
        fight();
        hit(C, A, 10);
        core.sessions.cancel(B, VoidReason.KILL_COMMAND);
        assertNoTrace();
        run(1);
        assertNoTrace();
    }

    @Test
    void aGameModeChangeCancelsTheFight() throws Exception {
        fight();
        core.sessions.cancel(A, VoidReason.GAME_MODE);
        assertNoTrace();
        fight();
        winAgainstB();
        assertEquals(1, history().size(), "a new fight counts");
    }

    @Test
    void aDecidedFightCannotBeCancelled() throws Exception {
        fight();
        core.sessions.onDeath(B, A, List.of());
        core.sessions.cancel(B, VoidReason.GAME_MODE); // sent to spectate after losing
        core.sessions.cancel(A, VoidReason.KILL_COMMAND);
        run(1);
        assertEquals(1, history().size());
        assertEquals(1, core.storage.profile(A).wins);
    }

    @Test
    void aFightWaitingForAnOpponentCanBeCancelled() throws Exception {
        fight();
        core.sessions.onQuit(B, DisconnectReason.TIMEOUT);
        assertTrue(core.sessions.isAwaitingReturn(B));
        core.sessions.cancel(A, VoidReason.KILL_COMMAND);
        assertFalse(core.sessions.isAwaitingReturn(B));
        run(60 * 20);
        assertNoTrace();
    }

    // ---- Chat ----

    @Test
    void playersAreToldOnlyWhenTrackingIsNotSilent() {
        fight();
        core.sessions.cancel(B, VoidReason.KILL_COMMAND);
        assertTrue(chat.isEmpty(), "silent by default");

        core.setConfig("silentTracking", "false");
        fight();
        core.sessions.cancel(B, VoidReason.KILL_COMMAND);
        for (UUID id : List.of(A, B)) assertTrue(told(id, "Bob was killed by a command"), chat.toString());
        fight();
        core.sessions.markVoid(A, VoidReason.WEAPON_DAMAGE);
        winAgainstB();
        for (UUID id : List.of(A, B)) assertTrue(told(id, "Alice's weapon"), chat.toString());
        assertFalse(told(A, "Elo"), "no result is announced");
        fight();
        core.sessions.cancel(B, VoidReason.GAME_MODE, "Admin");
        assertTrue(told(B, "Admin is in Creative or Spectator"), chat.toString());
    }

    @Test
    void aVoidSparHasNoReportButAlwaysAReason() throws Exception {
        core.spars.request(A, "Alice", B, "Bob");
        core.spars.accept(B, null);
        chat.clear();
        fight();
        core.sessions.markVoid(A, VoidReason.EFFECT);
        winAgainstB();
        assertEquals(0, reports);
        assertTrue(told(A, "Alice") && told(B, "Alice"), "spar messages ignore silentTracking");
        assertNoTrace();
    }
}
