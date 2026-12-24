package dev.pvpanalysis;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.export.Environment;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The dossier JSON with and without a kit, and the dataset, which knows nothing about kits. */
class KitDossierExportTest {
    private static final long DAY = 86_400_000L;

    /** The keys main wrote at 70c63fc for the same fights, in their order. */
    private static final List<String> KEYS_BEFORE_KITS = List.of("uuid", "name", "period_days", "generated_at", "skill",
            "elo", "peak_elo", "valid_fights_total", "overall_style", "tier", "next_tier", "target_tier",
            "points_to_next_tier", "strengths", "weaknesses", "recommendations", "fights", "valid_fights", "wins",
            "losses", "draws", "combat_logs", "win_rate", "elo_change", "avg_damage_dealt", "avg_damage_taken",
            "avg_crit_rate", "best_combo", "avg_fight_seconds", "retotems", "failed_retotems", "debuffs_thrown",
            "debuff_misses", "self_debuffs", "shield_blocks", "shield_parries", "jump_resets", "jump_reset_rate",
            "spear_hits", "cart_damage", "armor_wear", "armor_wear_dealt", "xp_bottles_used", "punished_breaks",
            "heals_used", "wasted_heals", "enemy_heals", "techniques", "period_style", "opponents", "loss_report",
            "timeline");

    @TempDir
    Path dir;
    private long millis = 1_700_000_000_000L;
    private long tick;
    private PvpAnalysis core;

    @BeforeEach
    void play() throws Exception {
        List<ItemInfo> gear = List.of(Arena.SWORD);
        core = new PvpAnalysis(dir.resolve("config.json"), dir.resolve("data"), () -> millis,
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
        fight(Arena.MACE, 5); // before the period
        millis += 20 * DAY;
        for (int i = 0; i < 5; i++) fight(Arena.SWORD, 0);
        for (int i = 0; i < 2; i++) fight(Arena.MACE, 5);
    }

    private void fight(ItemInfo weapon, double fall) {
        core.sessions.onActivity(A);
        core.sessions.onActivity(B);
        core.sessions.onHit(new Hit(A, B, 10, DamageKind.MELEE, weapon, fall, 1));
        core.sessions.onHit(new Hit(B, A, 6, DamageKind.MELEE, Arena.SWORD, 0, 1));
        for (int i = 0; i < 80; i++) core.tick(++tick);
        core.sessions.onHit(new Hit(A, B, 10, DamageKind.MELEE, weapon, fall, 1));
        core.sessions.onDeath(B, A, List.of());
        core.tick(++tick);
        millis += DAY / 2;
    }

    private JsonObject export(CombatKit kit) throws Exception {
        PlayerProfile p = core.storage.profile(A);
        Path file = core.exportDossier(p, 7, kit).get(10, TimeUnit.SECONDS);
        core.close();
        assertEquals(kit == null ? A + "_7d.json" : A + "_7d_" + kit.key + ".json", file.getFileName().toString());
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    @Test
    void generalDossierKeepsItsKeysAndAddsTheKits() throws Exception {
        JsonObject d = export(null);
        assertEquals(KEYS_BEFORE_KITS, d.keySet().stream().filter(k -> !k.equals("kits")).toList());
        assertFalse(d.has("kit"));
        assertFalse(d.has("confidence"));
        assertEquals(7, d.get("valid_fights").getAsInt());

        JsonObject kits = d.getAsJsonObject("kits");
        assertEquals(Set.of("mace", "sword"), kits.keySet());
        JsonObject sword = kits.getAsJsonObject("sword");
        assertEquals(Set.of("fights", "wins", "losses", "draws", "skill", "tier", "confidence"), sword.keySet());
        assertEquals(5, sword.get("fights").getAsInt());
        assertEquals(5, sword.get("wins").getAsInt());
        assertEquals("low", sword.get("confidence").getAsString(), "short fights weigh less than 1");
        JsonObject mace = kits.getAsJsonObject("mace");
        assertEquals(3, mace.get("fights").getAsInt(), "every stored fight, not only the period");
        assertEquals("UNRANKED", mace.get("tier").getAsString());
        assertTrue(mace.has("provisional_tier"));
    }

    @Test
    void kitDossierCoversOnlyTheFightsOfTheKit() throws Exception {
        JsonObject d = export(CombatKit.MACE);
        assertEquals("mace", d.get("kit").getAsString());
        assertEquals("low", d.get("confidence").getAsString());
        assertFalse(d.has("kits"));
        assertEquals(2, d.get("fights").getAsInt(), "of the period");
        assertEquals(2, d.get("valid_fights").getAsInt());
        assertEquals(2, d.getAsJsonArray("timeline").size());
        assertEquals(2, d.getAsJsonObject("loss_report").get("fights").getAsInt());
        assertEquals(3, d.get("valid_fights_total").getAsInt(), "of the stored fights");
        assertEquals("UNRANKED", d.get("tier").getAsString());
        assertEquals(2, d.get("fights_to_rank").getAsInt());
        assertTrue(d.getAsJsonObject("overall_style").getAsJsonObject("coefficients").get("mace").getAsDouble() > 0.9);
        assertFalse(Files.exists(dir.resolve("data/dossiers/" + A + "_7d.json")), "the general one is not touched");
    }

    /** The overall tier comes from the full profile: the projection of a kit no longer knows it. */
    @Test
    void kitDossierIsCoachedAtTheOverallTier() throws Exception {
        core.storage.profile(A).skill = PvpTier.LT2.threshold(core.config.get());
        JsonObject d = export(CombatKit.MACE);
        assertEquals("UNRANKED", d.get("tier").getAsString(), "of the kit");
        List<String> lines = d.getAsJsonArray("recommendations").asList().stream().map(JsonElement::getAsString)
                .toList();
        List<String> tips = Texts.ADVICE_TIPS.entrySet().stream()
                .filter(e -> lines.stream().anyMatch(l -> l.endsWith(": " + e.getValue().english())))
                .map(Map.Entry::getKey).toList();
        assertFalse(tips.isEmpty(), lines.toString());
        assertTrue(tips.stream().noneMatch(k -> k.contains(".beginner") || k.contains(".intermediate")),
                tips.toString());
        assertTrue(tips.stream().anyMatch(k -> k.contains(".advanced")), tips.toString());
    }

    @Test
    void exportNeverChangesTheProfile() throws Exception {
        Path file = dir.resolve("data/players/" + A + ".json");
        core.exportDossier(core.storage.profile(A), 7, CombatKit.MACE).get(10, TimeUnit.SECONDS);
        core.exportDossier(core.storage.profile(A), 7, null).get(10, TimeUnit.SECONDS);
        assertEquals(8, core.storage.profile(A).validFights);
        assertEquals(8, core.storage.profile(A).samples.size());
        core.close();
        assertEquals(8, JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("valid_fights").getAsInt());
    }

    @Test
    void historyAndDatasetKnowNothingAboutKits() throws Exception {
        assertEquals(4, FightRecord.SCHEMA_VERSION);
        Path file = core.exportDataset(new Environment("1", "test", "1", "1.21.1")).get(10, TimeUnit.SECONDS).file();
        core.close();
        assertEquals(5, JsonParser.parseString(Files.readAllLines(file).get(0)).getAsJsonObject()
                .get("dataset_version").getAsInt());
        for (Path p : List.of(file, dir.resolve("data/fights_history.jsonl"))) {
            for (String line : Files.readAllLines(p)) {
                assertFalse(line.contains("\"kit\"") || line.contains("\"kits\"") || line.contains("confidence"), line);
            }
        }
    }
}
