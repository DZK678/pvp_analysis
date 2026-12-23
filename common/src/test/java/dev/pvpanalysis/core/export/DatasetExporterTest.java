package dev.pvpanalysis.core.export;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.storage.StorageManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatasetExporterTest {
    private static final long NOW = 1_700_000_000_000L;
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();
    private static final Environment ENV = new Environment("1.2.3", "fabric", "0.16.14", "1.21.1");

    @TempDir
    Path dir;
    private StorageManager storage;
    private final PvpConfig config = new PvpConfig();

    @BeforeEach
    void open() {
        storage = new StorageManager(dir);
    }

    @AfterEach
    void close() {
        storage.close();
    }

    private static FightRecord fight(UUID winner, UUID loser, long start) {
        FightRecord r = new FightRecord();
        r.fightId = UUID.randomUUID();
        r.startedAt = start;
        r.timestamp = start + 30_000;
        r.durationSeconds = 30;
        r.type = "1v1";
        r.valid = true;
        FightRecord.Participant w = participant(winner, Outcome.WIN);
        FightRecord.Participant l = participant(loser, Outcome.LOSS);
        w.damageTo.put(loser, 42.5);
        w.gear = List.of(ItemInfo.of("minecraft:mace", 1));
        l.defeatedBy = winner;
        r.participants.add(w);
        r.participants.add(l);
        return r;
    }

    private static String name(UUID id) {
        return "Nick_" + id.toString().substring(0, 8);
    }

    private static FightRecord.Participant participant(UUID id, Outcome outcome) {
        FightRecord.Participant p = new FightRecord.Participant();
        p.uuid = id;
        p.name = name(id);
        p.outcome = outcome;
        return p;
    }

    private DatasetExporter.Result export() {
        return storage.exportDataset(DatasetExporter.metadata(ENV, config, NOW), NOW).join();
    }

    private static List<JsonObject> lines(DatasetExporter.Result r) throws Exception {
        return Files.readAllLines(r.file()).stream().map(l -> JsonParser.parseString(l).getAsJsonObject()).toList();
    }

    private static JsonObject player(JsonObject fight, int i) {
        return fight.getAsJsonArray("participants").get(i).getAsJsonObject();
    }

    private static String id(JsonObject fight, int i) {
        return player(fight, i).get("uuid").getAsString();
    }

    @Test
    void noNameAndNoUuidIsLeft() throws Exception {
        List<FightRecord> fights = List.of(fight(A, B, NOW), fight(B, C, NOW + 60_000));
        fights.forEach(storage::append);
        String text = Files.readString(export().file());
        for (UUID id : List.of(A, B, C)) {
            assertFalse(text.contains(id.toString()), "uuid");
            assertFalse(text.contains(name(id)), "name");
        }
        for (FightRecord f : fights) assertFalse(text.contains(f.fightId.toString()), "fight id, known to the webhook");
        assertFalse(text.matches("(?s).*[0-9a-f]{8}-[0-9a-f]{4}-.*"), "any other uuid");
        assertFalse(text.contains("\"name\""));
        assertFalse(text.contains("170000"), "absolute times");
    }

    @Test
    void uuidsInUnknownFieldsAreReplacedToo() throws Exception {
        String line = StorageManager.GSON.toJson(fight(A, B, NOW));
        Files.writeString(dir.resolve("fights_history.jsonl"), line.substring(0, line.length() - 1)
                + ",\"future\":{\"" + C + "\":[\"by " + A.toString().toUpperCase() + "\"]}}\n");
        DatasetExporter.Result r = export();
        assertEquals(3, r.players());
        JsonObject fight = lines(r).get(1);
        JsonObject future = fight.getAsJsonObject("future");
        assertTrue(future.keySet().iterator().next().matches("p_\\d{3}"), future.toString());
        assertTrue(future.toString().contains("by " + id(fight, 0)), future.toString());
    }

    @Test
    void pseudonymsAreStableWithinAFile() throws Exception {
        storage.append(fight(A, B, NOW));
        storage.append(fight(B, A, NOW + 60_000));
        storage.append(fight(C, A, NOW + 120_000));
        DatasetExporter.Result r = export();
        assertEquals(3, r.fights());
        assertEquals(3, r.players());
        List<JsonObject> lines = lines(r);
        JsonObject first = lines.get(1);
        JsonObject second = lines.get(2);
        JsonObject third = lines.get(3);
        String a = id(first, 0);
        String b = id(first, 1);
        assertEquals(Set.of("p_001", "p_002", "p_003"), Set.of(a, b, id(third, 0)));
        assertEquals(b, id(second, 0));
        assertEquals(a, id(second, 1));
        assertEquals(a, id(third, 1));
        assertEquals(a, player(first, 1).get("defeated_by").getAsString());
        assertEquals(42.5, player(first, 0).getAsJsonObject("damage_to").get(b).getAsDouble());
        assertEquals("f_00002", second.get("fight_id").getAsString());
        assertEquals(0, first.get("started_at").getAsLong());
        assertEquals(90_000, second.get("timestamp").getAsLong(), "time between fights is kept");
    }

    @Test
    void pseudonymsDoNotCarryOverToAnotherExport() throws Exception {
        List<UUID> players = Stream.generate(UUID::randomUUID).limit(40).toList();
        for (int i = 0; i < 40; i += 2) storage.append(fight(players.get(i), players.get(i + 1), NOW + i));
        DatasetExporter.Result one = export();
        DatasetExporter.Result two = export();
        assertNotEquals(one.file(), two.file(), "the same second");
        assertNotEquals(ids(one), ids(two));
        assertNotEquals(ids(one).stream().sorted().toList(), ids(one), "numbers do not follow the history");
    }

    private static List<String> ids(DatasetExporter.Result r) throws Exception {
        List<String> ids = new ArrayList<>();
        for (JsonObject f : lines(r).subList(1, lines(r).size())) {
            ids.add(id(f, 0));
            ids.add(id(f, 1));
        }
        return ids;
    }

    @Test
    void firstLineDescribesTheServerWithoutSecrets() throws Exception {
        config.skillWeights.mechanics = 0.4;
        config.webhook.url = "https://example.com/hook";
        config.webhook.token = "secret-token";
        storage.append(fight(A, B, NOW));
        DatasetExporter.Result r = export();
        assertTrue(r.file().getFileName().toString().matches("dataset-\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d\\.jsonl"));
        assertEquals(dir.resolve("exports"), r.file().getParent());
        JsonObject m = lines(r).get(0);
        assertEquals("metadata", m.get("record").getAsString());
        assertEquals("1.2.3", m.get("mod_version").getAsString());
        assertEquals("fabric", m.get("loader").getAsString());
        assertEquals("0.16.14", m.get("loader_version").getAsString());
        assertEquals("1.21.1", m.get("minecraft_version").getAsString());
        assertEquals("2023-11-14", m.get("exported_at").getAsString(), "the day only, not the moment");
        assertEquals(10, m.get("elo_step").getAsInt());
        assertEquals(1, m.get("fights").getAsInt());
        assertEquals(2, m.get("players").getAsInt());
        JsonObject c = m.getAsJsonObject("config");
        assertEquals(0.4, c.getAsJsonObject("skillWeights").get("mechanics").getAsDouble());
        assertEquals(950, c.getAsJsonObject("tierThresholds").get("HT1").getAsDouble());
        String text = Files.readString(r.file());
        assertFalse(text.contains("secret-token") || text.contains("example.com"));
    }

    /** A new setting has to be sorted: it either shapes the scores, or it stays out of the shared file. */
    @Test
    void everySettingIsEitherExportedOrKeptPrivate() {
        Set<String> all = new TreeSet<>(DatasetExporter.BALANCE_SETTINGS);
        all.addAll(List.of("silentTracking", "commandPermissionLevel", "viewOthersPermissionLevel", "sparEnabled",
                "sparDurationMinutes", "sparInviteTimeoutSeconds", "minFightsForTop", "topSize", "webhook",
                "measureLatency"));
        assertEquals(new TreeSet<>(Arrays.stream(PvpConfig.class.getFields())
                .filter(f -> !Modifier.isStatic(f.getModifiers())).map(Field::getName).toList()), all);
    }

    @Test
    void brokenLinesAreSkippedAndMissingFieldsStayMissing() throws Exception {
        String old = "{\"timestamp\":" + NOW + ",\"participants\":[{\"uuid\":\"" + A + "\",\"name\":\"Old\"}]}";
        Path history = dir.resolve("fights_history.jsonl");
        Files.writeString(history, "{\"fight_id\":\"cut\",\"participants\":[{\"uuid\":\"" + C + "\n\nnull\n[]\n{}\n"
                + "{\"participants\":[{\"name\":\"nobody\"}]}\n" + old + "\n");
        Files.write(history, new byte[]{(byte) 0xFF, (byte) 0xC3, '\n'}, StandardOpenOption.APPEND);
        DatasetExporter.Result r = export();
        assertEquals(1, r.fights());
        assertEquals(1, r.players());
        JsonObject fight = lines(r).get(1);
        assertEquals(Set.of("fight_id", "timestamp", "participants"), fight.keySet());
        assertEquals(Set.of("uuid"), player(fight, 0).keySet(), "an unmeasured value is not 0");
    }

    @Test
    void fightsAppendedDuringTheExportStayOut() throws Exception {
        Path history = dir.resolve("fights_history.jsonl");
        Files.writeString(history, StorageManager.GSON.toJson(fight(A, B, NOW)) + "\n");
        long size = Files.size(history);
        Files.writeString(history, StorageManager.GSON.toJson(fight(C, A, NOW)) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.APPEND);
        DatasetExporter.Result r = DatasetExporter.export(history, size, dir.resolve("out.jsonl"), new JsonObject());
        assertEquals(1, r.fights());
        assertEquals(2, lines(r).size());
    }

    @Test
    void eloIsRoundedInTheExportOnly() throws Exception {
        FightRecord f = fight(A, B, NOW);
        f.participants.get(0).eloBefore = 1013.7;
        f.participants.get(0).eloAfter = 1026.2;
        f.participants.get(1).eloBefore = 984.99;
        f.participants.get(1).eloAfter = 975.0;
        storage.append(f);
        JsonObject fight = lines(export()).get(1);
        assertEquals(1010, player(fight, 0).get("elo_before").getAsDouble());
        assertEquals(1030, player(fight, 0).get("elo_after").getAsDouble());
        assertEquals(980, player(fight, 1).get("elo_before").getAsDouble());
        assertEquals(980, player(fight, 1).get("elo_after").getAsDouble(), "a half rounds up");
        String history = Files.readString(dir.resolve("fights_history.jsonl"));
        assertTrue(history.contains("1013.7") && history.contains("1026.2"), "the local history stays exact");
    }

    @Test
    void roundElo() {
        assertEquals(1000, DatasetExporter.roundElo(1004.99));
        assertEquals(1010, DatasetExporter.roundElo(1005));
        assertEquals(0, DatasetExporter.roundElo(-4));
    }

    @Test
    void nothingToExport() {
        assertNull(export());
        assertFalse(Files.exists(dir.resolve("exports")));
    }
}
