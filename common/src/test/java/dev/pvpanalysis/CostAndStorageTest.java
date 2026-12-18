package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.config.ConfigManager;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.cost.CombatCostTracker;
import dev.pvpanalysis.core.cost.LossReport;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CostAndStorageTest {
    private static final long DAY = 86_400_000L;

    @TempDir
    Path dir;
    private long millis = 1_700_000_000_000L;
    private long tick;
    private final List<String> messages = new ArrayList<>();

    private PvpAnalysis open() throws Exception {
        return new PvpAnalysis(dir.resolve("config.json"), dir.resolve("data"), () -> millis,
                id -> new PlayerSnapshot(id.equals(A) ? "Alice" : "Bob", List.of()), id -> List.of(), (id, text) -> messages.add(text.english()));
    }

    private void fight(PvpAnalysis core, List<ItemInfo> loot) {
        core.sessions.onActivity(B);
        core.sessions.onHit(new Hit(A, B, 10, DamageKind.MELEE, Arena.SWORD, 0, 5));
        core.sessions.onTotemPop(B, A);
        for (int i = 0; i < 80; i++) core.tick(++tick);
        core.sessions.onHit(new Hit(A, B, 10, DamageKind.MELEE, Arena.SWORD, 0, 5));
        core.sessions.onDeath(B, A, loot);
        core.tick(++tick);
    }

    @Test
    void lootValueUsesTableEnchantsAndContainers() {
        CombatCostTracker costs = new CombatCostTracker(PvpConfig::new);
        ItemInfo helmet = ItemInfo.of("minecraft:netherite_helmet", 1,
                Map.of("minecraft:protection", 4, "minecraft:unbreaking", 3));
        assertEquals(370, costs.valueOf(helmet), 1e-9);
        assertEquals(300, costs.valueOf(ItemInfo.of("minecraft:totem_of_undying", 3)), 1e-9);
        assertEquals(0, costs.valueOf(ItemInfo.of("minecraft:dirt", 64)), 1e-9);

        ItemInfo shulker = new ItemInfo("minecraft:red_shulker_box", 1, null, Map.of(), 0, 0,
                List.of(ItemInfo.of("minecraft:totem_of_undying", 2)));
        assertEquals(250, costs.valueOf(shulker), 1e-9);

        List<FightRecord.LostItem> lines = costs.priceLoot(List.of(shulker, ItemInfo.of("minecraft:totem_of_undying", 1)));
        assertEquals("minecraft:totem_of_undying", lines.get(0).id);
        assertEquals(3, lines.get(0).count);
        assertEquals(350, lines.stream().mapToDouble(l -> l.value).sum(), 1e-9, "no double counting");
    }

    @Test
    void consumedValueIncludesArmorWear() {
        CombatCostTracker costs = new CombatCostTracker(PvpConfig::new);
        assertEquals(100 + 30 + 10, costs.consumedValue(
                Map.of("minecraft:totem_of_undying", 1, "minecraft:golden_apple", 2), 50), 1e-9);
    }

    @Test
    void lossesAreFilteredByPeriodAndSurviveRestart() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of(ItemInfo.of("minecraft:mace", 1)));
        millis += 10 * DAY;
        fight(core, List.of(ItemInfo.of("minecraft:elytra", 1)));
        core.close();

        core = open();
        assertEquals(2, Files.readAllLines(dir.resolve("data/fights_history.jsonl")).size());
        assertEquals("Bob", core.storage.profile(B).name);
        assertEquals(2, core.storage.profile(B).losses);

        LossReport week = LossReport.of(B, core.storage.fightsSince(B, millis - 7 * DAY).get(), millis - 7 * DAY);
        assertEquals(1, week.fights);
        assertEquals(400, week.lostLootValue, 1e-9);
        assertEquals(102, week.consumedValue, 1e-9);
        assertEquals(502, week.totalValue, 1e-9);
        LossReport month = LossReport.of(B, core.storage.fightsSince(B, millis - 30 * DAY).get(), millis - 30 * DAY);
        assertEquals(900, month.lostLootValue, 1e-9);
        assertEquals(2, month.consumables.get("minecraft:totem_of_undying"));
        assertEquals(400, core.storage.lastFight(B).get().participant(B).lostLootValue, 1e-9);
        core.close();
    }

    @Test
    void corruptHistoryLineAndProfileAreSkipped() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of());
        core.close();
        Files.writeString(dir.resolve("data/fights_history.jsonl"), "{\"fight_id\":\"trunc",
                java.nio.file.StandardOpenOption.APPEND);
        Files.writeString(dir.resolve("data/players/" + A + ".json"), "{broken");
        core = open();
        assertNull(core.storage.profile(A));
        assertTrue(Files.exists(dir.resolve("data/players/" + A + ".json.corrupt")));
        assertNotNull(core.storage.lastFight(B).get());
        core.close();
    }

    @Test
    void silentByDefault() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of());
        assertEquals(List.of(), messages);
        assertNull(core.setConfig("silentTracking", "false"));
        fight(core, List.of());
        assertEquals(4, messages.size(), "start and end for both players");
        core.close();
    }

    @Test
    void configChangesLiveAndPersists() throws Exception {
        Path file = dir.resolve("config.json");
        ConfigManager config = new ConfigManager(file);
        config.load();
        assertNull(config.set("combatTimeoutSeconds", "40"));
        assertNull(config.set("killOnCombatLog", "true"));
        assertNull(config.set("skillWeights.mechanics", "0.5"));
        assertNull(config.set("itemValues.minecraft:dirt", "1"));
        assertNotNull(config.set("combatTimeoutSeconds", "0"));
        assertNotNull(config.set("combatTimeoutSeconds", "2.5"));
        assertNotNull(config.set("killOnCombatLog", "yes"));
        assertNotNull(config.set("webhook", "x"));
        assertNotNull(config.set("noSuchKey", "1"));
        assertNotNull(config.set("maxEloLoss", "NaN"));
        assertNull(config.set("combatLogGraceSeconds", "60"));
        assertNotNull(config.set("combatLogGraceSeconds", "-1"));
        assertNull(config.set("ignoreTimeoutCombatLog", "true"));
        assertNull(config.set("combatLogMinDamage", "6.5"));
        assertNotNull(config.set("combatLogMinDamage", "-1"));
        assertNull(config.set("webhook.token", "secret"));
        assertEquals("********", config.display("webhook.token"));

        ConfigManager reloaded = new ConfigManager(file);
        reloaded.load();
        assertEquals(40, reloaded.get().combatTimeoutSeconds);
        assertTrue(reloaded.get().killOnCombatLog);
        assertTrue(reloaded.get().silentTracking);
        assertEquals(1.0, reloaded.get().itemValues.get("minecraft:dirt"));
    }

    @Test
    void brokenConfigIsBackedUp() throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{ nope");
        ConfigManager config = new ConfigManager(file);
        config.load();
        assertEquals(25, config.get().combatTimeoutSeconds);
        assertEquals("{ nope", Files.readString(dir.resolve("config.json.broken")));
    }

    @Test
    void topNeedsMinimumFights() throws Exception {
        PvpAnalysis core = open();
        for (int i = 0; i < 5; i++) {
            assertEquals(0, core.top(false).size());
            fight(core, List.of());
            millis += DAY;
        }
        assertEquals(List.of("Alice", "Bob"), core.top(false).stream().map(p -> p.name).toList());
        core.close();
    }

    @Test
    void webhookSendsFightAndDossier() throws Exception {
        BlockingQueue<String> bodies = new ArrayBlockingQueue<>(10);
        BlockingQueue<String> auth = new ArrayBlockingQueue<>(10);
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        http.createContext("/", exchange -> {
            auth.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        http.start();
        try {
            PvpAnalysis core = open();
            fight(core, List.of());
            assertFalse(core.config.get().webhook.enabled);
            core.setConfig("webhook.url", "http://127.0.0.1:" + http.getAddress().getPort() + "/hook");
            core.setConfig("webhook.token", "s3cret");
            core.setConfig("webhook.enabled", "true");
            millis += DAY;
            fight(core, List.of(ItemInfo.of("minecraft:mace", 1)));

            JsonObject fight = JsonParser.parseString(bodies.poll(10, TimeUnit.SECONDS)).getAsJsonObject();
            assertEquals("Bearer s3cret", auth.poll());
            assertEquals("fight_finished", fight.get("event").getAsString());
            JsonObject p = fight.getAsJsonObject("fight").getAsJsonArray("participants").get(1).getAsJsonObject();
            for (String key : List.of("skill_before", "skill_after", "elo_before", "elo_after", "techniques", "style",
                    "gear", "consumables", "lost_loot", "lost_loot_value", "damage_share")) {
                assertTrue(p.has(key), key);
            }

            Path file = core.exportDossier(core.storage.profile(B), 7).get(10, TimeUnit.SECONDS);
            JsonObject dossier = JsonParser.parseString(bodies.poll(10, TimeUnit.SECONDS)).getAsJsonObject();
            assertEquals("player_dossier", dossier.get("event").getAsString());
            assertEquals(2, dossier.getAsJsonObject("dossier").get("valid_fights").getAsInt());
            core.close();
            assertTrue(Files.exists(file));
            assertEquals(0, bodies.size());
        } finally {
            http.stop(0);
        }
    }
}
