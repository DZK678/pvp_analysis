package dev.pvpanalysis;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.text.Msg;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Older profiles get their kits from the fight history, once: none yet (version 2) or the old rules (version 3). */
class KitBackfillTest {
    private static final long DAY = 86_400_000L;

    @TempDir
    Path dir;
    private long millis = 1_700_000_000_000L;
    private long tick;

    private PvpAnalysis open() throws Exception {
        List<ItemInfo> gear = List.of(Arena.SWORD);
        return new PvpAnalysis(dir.resolve("config.json"), dir.resolve("data"), () -> millis,
                id -> new PlayerSnapshot(id.equals(A) ? "Alice" : "Bob", gear), id -> List.of(), new Notifier() {
            @Override
            public void message(UUID to, Msg text) {
            }

            @Override
            public void sparInvite(UUID to, String from) {
            }

            @Override
            public void sparReport(UUID to, SparReport report) {
            }
        });
    }

    private void fight(PvpAnalysis core, ItemInfo weapon, double fall) {
        core.sessions.onActivity(A);
        core.sessions.onActivity(B);
        core.sessions.onHit(new Hit(A, B, 10, DamageKind.MELEE, weapon, fall, 1));
        core.sessions.onHit(new Hit(B, A, 6, DamageKind.MELEE, Arena.SWORD, 0, 1));
        for (int i = 0; i < 80; i++) core.tick(++tick);
        core.sessions.onHit(new Hit(A, B, 10, DamageKind.MELEE, weapon, fall, 1));
        core.sessions.onDeath(B, A, List.of());
        core.tick(++tick);
        millis += DAY;
    }

    /** Seven fights of A against B, the last two with a mace. */
    private void play() throws Exception {
        PvpAnalysis core = open();
        for (int i = 0; i < 5; i++) fight(core, Arena.SWORD, 0);
        for (int i = 0; i < 2; i++) fight(core, Arena.MACE, 5);
        core.close();
    }

    private Path history() {
        return dir.resolve("data/fights_history.jsonl");
    }

    private Path file(UUID id) {
        return dir.resolve("data/players/" + id + ".json");
    }

    private JsonObject json(UUID id) throws Exception {
        return JsonParser.parseString(Files.readString(file(id))).getAsJsonObject();
    }

    /** Rewrites a profile as the version before kits wrote it. */
    private void downgrade(UUID id) throws Exception {
        JsonObject json = json(id);
        json.addProperty("schema_version", 2);
        for (JsonElement s : json.getAsJsonArray("samples")) {
            for (String key : List.of("kit", "outcome", "techniques")) s.getAsJsonObject().remove(key);
        }
        Files.writeString(file(id), json.toString());
    }

    private static List<CombatKit> kits(PlayerProfile p) {
        return p.samples.stream().map(s -> s.kit).toList();
    }

    private static void assertUntold(FightSample s) {
        assertNull(s.kit);
        assertNull(s.outcome);
        assertNull(s.techniques);
    }

    @Test
    void newFightsStoreTheirKit() throws Exception {
        play();
        PvpAnalysis core = open();
        PlayerProfile a = core.storage.profile(A);
        assertEquals(4, a.schemaVersion);
        assertEquals(List.of(CombatKit.SWORD, CombatKit.SWORD, CombatKit.SWORD, CombatKit.SWORD, CombatKit.SWORD,
                CombatKit.MACE, CombatKit.MACE), kits(a));
        assertTrue(a.samples.stream().allMatch(s -> s.outcome == Outcome.WIN));
        assertNull(a.samples.get(0).techniques, "none, so nothing is stored");
        PlayerProfile b = core.storage.profile(B);
        assertTrue(b.samples.stream().allMatch(s -> s.kit == CombatKit.SWORD && s.outcome == Outcome.LOSS));
        core.close();
        assertEquals("mace", json(A).getAsJsonArray("samples").get(6).getAsJsonObject().get("kit").getAsString());
    }

    @Test
    void oldProfilesGetTheSameAsNewFights() throws Exception {
        play();
        JsonObject a = json(A);
        JsonObject b = json(B);
        PvpAnalysis before = open();
        String tier = before.tier(before.storage.profile(A)).name();
        before.close();
        downgrade(A);
        downgrade(B);

        PvpAnalysis core = open();
        PlayerProfile p = core.storage.profile(A);
        assertEquals(tier, core.tier(p).name());
        assertEquals(a.get("skill").getAsDouble(), p.skill);
        assertEquals(a.get("elo").getAsDouble(), p.elo);
        assertEquals(a.get("peak_elo").getAsDouble(), p.peakElo);
        core.close();
        // Both players of every fight, and nothing else in the files changed: Skill, Elo, counters, other samples
        assertEquals(a, json(A));
        assertEquals(b, json(B));
    }

    @Test
    void techniquesComeBackToo() throws Exception {
        PvpAnalysis core = open();
        fight(core, Arena.SPEAR, 0);
        core.close();
        JsonObject a = json(A);
        JsonObject line = JsonParser.parseString(Files.readString(history())).getAsJsonObject();
        JsonObject techniques = new JsonObject();
        techniques.addProperty("spear_jab", 3);
        line.getAsJsonArray("participants").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(p -> p.get("uuid").getAsString().equals(A.toString())).findFirst().orElseThrow()
                .add("techniques", techniques);
        Files.writeString(history(), line + "\n");
        downgrade(A);
        core = open();
        FightSample s = core.storage.profile(A).samples.get(0);
        assertEquals(Map.of("spear_jab", 3), s.techniques);
        assertEquals(a.get("technique_totals").getAsJsonObject().size(),
                core.storage.profile(A).techniqueTotals.size(), "the overall totals stay");
        core.close();
    }

    @Test
    void missingRecordAndBrokenLinesLeaveOnlyThatSampleEmpty() throws Exception {
        play();
        downgrade(A);
        List<String> lines = new ArrayList<>(Files.readAllLines(history()));
        lines.set(1, lines.get(1).substring(0, 60)); // cut off by a crash
        lines.set(3, "{\"fight_id\":\"x\",\"timestamp\":");
        lines.set(5, "not json at all");
        lines.add(4, "{\"timestamp\":" + JsonParser.parseString(lines.get(4)).getAsJsonObject().get("timestamp")
                + ",\"participants\":[{\"name\":\"nobody\"},null]}");
        Files.writeString(history(), String.join("\n", lines) + "\n");
        PvpAnalysis core = open();
        PlayerProfile a = core.storage.profile(A);
        assertEquals(4, a.schemaVersion);
        for (int i : new int[]{1, 3, 5}) assertUntold(a.samples.get(i));
        for (int i : new int[]{0, 2, 4}) assertEquals(CombatKit.SWORD, a.samples.get(i).kit, "fight " + i);
        assertEquals(CombatKit.MACE, a.samples.get(6).kit);
        core.close();
    }

    @Test
    void missingHistoryIsASuccess() throws Exception {
        play();
        downgrade(A);
        Files.delete(history());
        PvpAnalysis core = open();
        PlayerProfile a = core.storage.profile(A);
        assertEquals(4, a.schemaVersion);
        a.samples.forEach(KitBackfillTest::assertUntold);
        core.close();
        assertEquals(4, json(A).get("schema_version").getAsInt(), "saved");
    }

    @Test
    void secondStartDoesNotReadTheHistoryAgain() throws Exception {
        play();
        downgrade(A);
        List<String> lines = Files.readAllLines(history());
        Files.write(history(), lines.subList(1, lines.size()));
        open().close();
        Files.write(history(), lines);
        PvpAnalysis core = open();
        assertUntold(core.storage.profile(A).samples.get(0));
        assertEquals(CombatKit.SWORD, core.storage.profile(A).samples.get(1).kit);
        core.close();
    }

    @Test
    void unreadableHistoryIsTriedAgainOnTheNextStart() throws Exception {
        play();
        downgrade(A);
        Path aside = dir.resolve("aside.jsonl");
        Files.move(history(), aside);
        Files.createDirectory(history()); // opening it fails
        PvpAnalysis core = open();
        PlayerProfile a = core.storage.profile(A);
        assertEquals(2, a.schemaVersion);
        assertEquals("Alice", a.name, "the server starts as usual");
        core.close();
        assertEquals(2, json(A).get("schema_version").getAsInt());

        Files.delete(history());
        Files.move(aside, history());
        core = open();
        assertEquals(4, core.storage.profile(A).schemaVersion);
        assertTrue(kits(core.storage.profile(A)).stream().allMatch(Objects::nonNull));
        core.close();
    }

    /** A version 3 profile whose kits were worked out by the old rules: every sample says it was an SMP loss. */
    private void asVersionThree(UUID id) throws Exception {
        JsonObject json = json(id);
        json.addProperty("schema_version", 3);
        for (JsonElement s : json.getAsJsonArray("samples")) {
            JsonObject sample = s.getAsJsonObject();
            sample.addProperty("kit", "smp");
            sample.addProperty("outcome", "LOSS");
            JsonObject techniques = new JsonObject();
            techniques.addProperty("stun_slam", 9);
            sample.add("techniques", techniques);
        }
        Files.writeString(file(id), json.toString());
    }

    @Test
    void versionThreeKitsAreWorkedOutAgainAndNothingElseChanges() throws Exception {
        play();
        JsonObject a = json(A);
        JsonObject b = json(B);
        asVersionThree(A);
        asVersionThree(B);

        open().close();
        // The kit, outcome and techniques of every sample are what a new fight stores; Skill, Elo, counters and
        // technique totals are untouched
        assertEquals(a, json(A));
        assertEquals(b, json(B));
        open().close();
        assertEquals(a, json(A), "a second run changes nothing");
    }

    @Test
    void versionThreeWithoutAHistoryKeepsItsKits() throws Exception {
        play();
        asVersionThree(A);
        JsonObject before = json(A);
        Files.delete(history());
        open().close();
        before.addProperty("schema_version", 4);
        assertEquals(before, json(A));
    }

    @Test
    void unreadableHistoryKeepsVersionThree() throws Exception {
        play();
        asVersionThree(A);
        JsonObject before = json(A);
        Files.delete(history());
        Files.createDirectory(history()); // opening it fails
        PvpAnalysis core = open();
        assertEquals(3, core.storage.profile(A).schemaVersion);
        core.close();
        assertEquals(before, json(A));
    }

    @Test
    void damagedRecordLeavesTheSampleAsItWas() throws Exception {
        play();
        asVersionThree(A);
        List<String> lines = new ArrayList<>(Files.readAllLines(history()));
        JsonObject line = JsonParser.parseString(lines.get(0)).getAsJsonObject();
        line.getAsJsonArray("participants").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(p -> p.get("uuid").getAsString().equals(A.toString())).findFirst().orElseThrow()
                .add("gear", JsonParser.parseString("[null]"));
        lines.set(0, line.toString());
        Files.writeString(history(), String.join("\n", lines) + "\n");

        PvpAnalysis core = open();
        PlayerProfile a = core.storage.profile(A);
        assertEquals(4, a.schemaVersion);
        FightSample damaged = a.samples.get(0);
        assertEquals(CombatKit.SMP, damaged.kit);
        assertEquals(Outcome.LOSS, damaged.outcome);
        assertEquals(Map.of("stun_slam", 9), damaged.techniques);
        assertEquals(CombatKit.SWORD, a.samples.get(1).kit);
        core.close();
    }

    @Test
    void fightsFromBeforeAResetStayOut() throws Exception {
        PvpAnalysis core = open();
        fight(core, Arena.MACE, 5);
        core.storage.reset(A, "Alice", 1000, millis);
        millis += DAY;
        fight(core, Arena.SWORD, 0);
        core.close();
        downgrade(A);
        core = open();
        PlayerProfile a = core.storage.profile(A);
        assertEquals(List.of(CombatKit.SWORD), kits(a));
        assertEquals(1, a.wins);
        core.close();
        assertEquals(2, Files.readAllLines(history()).size(), "the history is only read");
    }

    /** Samples without a time must not make it read the whole history, nor match anything. */
    @Test
    void sampleWithoutATimestampStaysEmpty() throws Exception {
        play();
        downgrade(A);
        JsonObject json = json(A);
        json.getAsJsonArray("samples").get(0).getAsJsonObject().remove("timestamp");
        Files.writeString(file(A), json.toString());
        PvpAnalysis core = open();
        assertUntold(core.storage.profile(A).samples.get(0));
        assertEquals(CombatKit.SWORD, core.storage.profile(A).samples.get(1).kit);
        core.close();
    }
}
