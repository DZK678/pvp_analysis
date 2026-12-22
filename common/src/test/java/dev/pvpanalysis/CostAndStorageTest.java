package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.pvpanalysis.core.Notifier;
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
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.text.Msg;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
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
    private static final long DECAY_TICKS = 20 * 60 * 10;

    @TempDir
    Path dir;
    private long millis = 1_700_000_000_000L;
    private long tick;
    private final List<String> messages = new ArrayList<>();

    private PvpAnalysis open() throws Exception {
        return new PvpAnalysis(dir.resolve("config.json"), dir.resolve("data"), () -> millis,
                id -> new PlayerSnapshot(id.equals(A) ? "Alice" : "Bob", List.of()), id -> List.of(), new Notifier() {
            @Override
            public void message(UUID to, Msg text) {
                messages.add(text.english());
            }

            @Override
            public void sparInvite(UUID to, String from) {
                throw new AssertionError("no spars here");
            }

            @Override
            public void sparReport(UUID to, SparReport report) {
                throw new AssertionError("no spars here");
            }
        });
    }

    private void fight(PvpAnalysis core, List<ItemInfo> loot) {
        core.sessions.onActivity(B);
        core.sessions.onHit(new Hit(A, B, 10, DamageKind.MELEE, Arena.SWORD, 0, 5));
        core.sessions.onTotemPop(B, A, true);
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
    void consumedValueIncludesArmorWearOnlyWhenPriced() {
        PvpConfig c = new PvpConfig();
        CombatCostTracker costs = new CombatCostTracker(() -> c);
        Map<String, Integer> used = Map.of("minecraft:totem_of_undying", 1, "minecraft:golden_apple", 2);
        assertEquals(130, costs.consumedValue(used, 50), 1e-9, "Damage Ratio already judges the wear");
        c.armorWearPointValue = 0.2;
        assertEquals(140, costs.consumedValue(used, 50), 1e-9);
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
        assertEquals(100, week.consumedValue, 1e-9);
        assertEquals(500, week.totalValue, 1e-9);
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
    void profileThatCannotBeRenamedDoesNotStopTheServer() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of());
        core.close();
        Files.writeString(dir.resolve("data/players/" + A + ".json"), "{broken");
        // A non-empty directory in the way makes the rename fail
        Files.createDirectories(dir.resolve("data/players/" + A + ".json.corrupt/x"));
        core = open();
        assertNull(core.storage.profile(A));
        assertNotNull(core.storage.profile(B), "the other profiles are loaded");
        core.close();
    }

    @Test
    void enablingDecayIsNotRetroactive() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of());
        core.storage.profile(A).elo = 1200;
        millis += 100 * DAY;
        assertNull(core.setConfig("eloDecayEnabled", "true"));
        millis += DAY;
        core.tick(DECAY_TICKS);
        assertEquals(1198, core.storage.profile(A).elo, 1e-9, "one day at 2 per day");
        core.close();
    }

    @Test
    void decayOfANewPlayerStartsAtTheFirstFight() throws Exception {
        PvpAnalysis core = open();
        assertNull(core.setConfig("eloDecayEnabled", "true"));
        fight(core, List.of());
        assertEquals(millis, core.storage.profile(A).lastDecayAt);
        // Stopped before the first decay interval: the downtime still counts
        core.storage.profile(A).elo = 1200;
        core.storage.save(core.storage.profile(A));
        core.close();
        millis += 20 * DAY;
        core = open();
        assertEquals(1200 - 6 * 2, core.storage.profile(A).elo, 1e-9, "20 days minus the 14 day delay");
        core.close();
    }

    @Test
    void enablingDecayInTheFileWhileStoppedIsNotRetroactive() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of());
        core.storage.profile(A).elo = 1200;
        core.storage.save(core.storage.profile(A));
        core.close();
        millis += 100 * DAY;
        Path file = dir.resolve("config.json");
        Files.writeString(file, Files.readString(file).replace("\"eloDecayEnabled\": false", "\"eloDecayEnabled\": true"));
        core = open();
        assertTrue(core.config.get().eloDecayEnabled);
        assertEquals(1200, core.storage.profile(A).elo, 1e-9);
        core.close();
        // The start of the decay is remembered: from here on downtime counts
        millis += 5 * DAY;
        core = open();
        assertEquals(1190, core.storage.profile(A).elo, 1e-9);
        core.close();
    }

    @Test
    void firstTickDoesNotRepeatTheDecayOfTheStart() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of());
        core.setConfig("eloDecayEnabled", "true");
        core.storage.profile(A).elo = 1200;
        millis += 100 * DAY;
        core.tick(0);
        assertEquals(1200, core.storage.profile(A).elo, 1e-9);
        core.tick(DECAY_TICKS);
        assertEquals(1200 - 86 * 2, core.storage.profile(A).elo, 1e-9);
        core.close();
    }

    @Test
    void historyReadSeesTheWritesQueuedBeforeIt() throws Exception {
        PvpAnalysis core = open();
        for (int i = 0; i < 20; i++) {
            fight(core, List.of());
            FightRecord last = core.storage.lastFight(B).get(10, TimeUnit.SECONDS);
            assertEquals(millis, last.timestamp);
            millis += DAY;
        }
        core.close();
    }

    @Test
    void profilesAreSavedWhileAHistoryReadIsStuck() throws Exception {
        Path history = dir.resolve("data/fights_history.jsonl");
        PvpAnalysis core = open();
        // Opening a pipe blocks until the other end is opened
        Assumptions.assumeTrue(mkfifo(history), "needs mkfifo");
        CompletableFuture<List<FightRecord>> stuck = core.storage.fightsSince(A, 1);
        try {
            core.storage.save(core.storage.getOrCreate(A, "Alice", 1000));
            Path saved = dir.resolve("data/players/" + A + ".json");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!Files.exists(saved) && System.nanoTime() < deadline) Thread.sleep(10);
            assertTrue(Files.exists(saved), "the profile is written");
            assertFalse(stuck.isDone());
        } finally {
            Files.newOutputStream(history).close();
        }
        assertEquals(List.of(), stuck.get(10, TimeUnit.SECONDS));
        core.close();
    }

    private static boolean mkfifo(Path file) throws InterruptedException {
        try {
            return new ProcessBuilder("mkfifo", file.toString()).start().waitFor() == 0;
        } catch (IOException e) {
            return false;
        }
    }

    @Test
    void profilesCarryASchemaVersion() throws Exception {
        PvpAnalysis core = open();
        fight(core, List.of());
        core.close();
        Path file = dir.resolve("data/players/" + A + ".json");
        JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(2, json.get("schema_version").getAsInt());

        // A file from before the field existed; its decay marker was not reliable
        json.remove("schema_version");
        json.addProperty("last_decay_at", 5L);
        JsonObject full = new JsonObject();
        full.addProperty("weight", 1.0);
        JsonObject repeat = new JsonObject();
        repeat.addProperty("weight", 0.25);
        json.getAsJsonArray("samples").add(full);
        json.getAsJsonArray("samples").add(repeat);
        Files.writeString(file, json.toString());
        core = open();
        PlayerProfile old = core.storage.profile(A);
        assertEquals("Alice", old.name);
        assertEquals(1, old.wins);
        assertEquals(2, old.schemaVersion);
        int n = old.samples.size();
        assertFalse(old.samples.get(n - 2).repeat);
        assertTrue(old.samples.get(n - 1).repeat, "a weight below 1 meant a repeat opponent");
        assertEquals(0, old.lastDecayAt);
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
        assertNull(config.set("webhook.url", "https://discord.com/api/webhooks/123/s3cr3t-T0ken?wait=true"));
        assertEquals("https://discord.com/***", config.display("webhook.url"), "the token is in the path");

        ConfigManager reloaded = new ConfigManager(file);
        reloaded.load();
        assertEquals(40, reloaded.get().combatTimeoutSeconds);
        assertTrue(reloaded.get().killOnCombatLog);
        assertTrue(reloaded.get().silentTracking);
        assertEquals(1.0, reloaded.get().itemValues.get("minecraft:dirt"));
    }

    @Test
    void combatLoggersAreKilledOnlyWhenAnAdminTurnsItOn() throws Exception {
        ConfigManager config = new ConfigManager(dir.resolve("config.json"));
        config.load();
        assertFalse(config.get().killOnCombatLog);
        assertTrue(config.keys().contains("killOnCombatLog"));
        assertEquals("false", config.display("killOnCombatLog"));
        assertNull(config.set("killOnCombatLog", "true"));
        assertTrue(config.get().killOnCombatLog);
    }

    /** The file holds every key, so a server from before the rebalance has the old defaults written out. */
    @Test
    void oldDefaultsInTheConfigFileAreUpdatedOnce() throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                {"killOnCombatLog": true, "efficiencyCostReference": 150.0, "armorWearPointValue": 0.2,
                 "techniques": {"shieldParryMaxTicks": 8, "jumpResetTicks": 6}}""");
        ConfigManager config = new ConfigManager(file);
        config.load();
        assertEquals(300, config.get().efficiencyCostReference);
        assertEquals(0, config.get().armorWearPointValue);
        assertEquals(11, config.get().techniques.shieldParryMaxTicks);
        assertEquals(6, config.get().techniques.jumpResetTicks);
        assertTrue(config.get().killOnCombatLog, "the admin's own choice stays");
        assertFalse(config.keys().contains("configVersion"), "not a setting");

        assertNull(config.set("efficiencyCostReference", "150"));
        ConfigManager reloaded = new ConfigManager(file);
        reloaded.load();
        assertEquals(150, reloaded.get().efficiencyCostReference, "set on purpose after the update");
    }

    @Test
    void customisedValuesSurviveTheConfigUpdate() throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                {"efficiencyCostReference": 200.0, "armorWearPointValue": 0.5,
                 "techniques": {"shieldParryMaxTicks": 7}}""");
        ConfigManager config = new ConfigManager(file);
        config.load();
        assertEquals(200, config.get().efficiencyCostReference);
        assertEquals(0.5, config.get().armorWearPointValue);
        assertEquals(7, config.get().techniques.shieldParryMaxTicks);
    }

    private static final String[] TIERS = {"LT6", "MT6", "HT6", "LT5", "MT5", "HT5", "LT4", "MT4", "HT4",
            "LT3", "MT3", "HT3", "LT2", "MT2", "HT2", "LT1", "MT1", "HT1"};
    private static final double[] DEFAULT_SCALE =
            {0, 90, 175, 250, 320, 385, 450, 510, 570, 630, 685, 735, 785, 830, 870, 905, 930, 950};
    /** The tierThresholds of the 12-tier scale, as versions before the middle tiers wrote them. */
    private static final String OLD_SCALE = """
            {"LT6": 0.0, "HT6": 150.0, "LT5": 250.0, "HT5": 350.0, "LT4": 450.0, "HT4": 540.0, "LT3": 630.0,
             "HT3": 710.0, "LT2": 785.0, "HT2": 850.0, "LT1": 905.0, "HT1": 950.0}""";

    private Path configFile(String json) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, json);
        return file;
    }

    private static ConfigManager loaded(Path file) {
        ConfigManager config = new ConfigManager(file);
        config.load();
        return config;
    }

    private static void assertDefaultScale(PvpConfig c) {
        assertEquals(TIERS.length, c.tierThresholds.size(), c.tierThresholds.toString());
        for (int i = 0; i < TIERS.length; i++) {
            assertEquals(DEFAULT_SCALE[i], c.tierThresholds.get(TIERS[i]), TIERS[i]);
        }
        assertEquals(List.of(TIERS), List.copyOf(c.tierThresholds.keySet()), "listed from LT6 to HT1");
    }

    private void assertNotBackedUp() {
        assertFalse(Files.exists(dir.resolve("config.json.broken")), "the config was rejected");
    }

    private static int savedVersion(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("configVersion").getAsInt();
    }

    @Test
    void oldDefaultTierScaleIsReplacedAndOtherSettingsStay() throws Exception {
        Path file = configFile("""
                {"configVersion": 1, "killOnCombatLog": true, "webhook": {"url": "https://bot.example/hook"},
                 "tierThresholds": %s}""".formatted(OLD_SCALE));
        PvpConfig c = loaded(file).get();
        assertDefaultScale(c);
        assertTrue(c.killOnCombatLog);
        assertEquals("https://bot.example/hook", c.webhook.url);
        assertNotBackedUp();
        assertEquals(2, savedVersion(file));
    }

    @Test
    void customTierScaleIsKeptAndTheMiddleTiersGoHalfway() throws Exception {
        Path file = configFile("""
                {"configVersion": 1, "tierThresholds": %s}"""
                .formatted(OLD_SCALE.replace("\"HT6\": 150.0", "\"HT6\": 200.0")));
        PvpConfig c = loaded(file).get();
        assertNotBackedUp();
        // Every old value stays, also the eleven that equal the old default
        double[] expected = {0, 100, 200, 250, 300, 350, 450, 495, 540, 630, 670, 710, 785, 817.5, 850, 905,
                927.5, 950};
        for (int i = 0; i < TIERS.length; i++) {
            assertEquals(expected[i], c.tierThresholds.get(TIERS[i]), TIERS[i]);
        }
        assertEquals(List.of(TIERS), List.copyOf(c.tierThresholds.keySet()));
    }

    @Test
    void configFromBeforeVersionsGetsEveryMigration() throws Exception {
        Path file = configFile("""
                {"efficiencyCostReference": 150.0, "tierThresholds": %s}""".formatted(OLD_SCALE));
        PvpConfig c = loaded(file).get();
        assertEquals(300, c.efficiencyCostReference);
        assertDefaultScale(c);
        assertNotBackedUp();
        assertEquals(2, savedVersion(file));
    }

    @Test
    void configWithoutATierScaleGetsTheNewOne() throws Exception {
        Path file = configFile("{\"configVersion\": 1, \"killOnCombatLog\": true}");
        PvpConfig c = loaded(file).get();
        assertDefaultScale(c);
        assertTrue(c.killOnCombatLog);
        assertNotBackedUp();
    }

    @Test
    void tierMigrationRunsOnce() throws Exception {
        Path file = configFile("{\"configVersion\": 1, \"tierThresholds\": %s}".formatted(OLD_SCALE));
        loaded(file);
        String migrated = Files.readString(file);
        ConfigManager again = loaded(file);
        assertEquals(migrated, Files.readString(file), "a second load changes nothing");

        assertNull(again.set("tierThresholds.MT6", "149"));
        assertNull(again.set("tierThresholds.HT6", "150"));
        PvpConfig c = loaded(file).get();
        assertEquals(150, c.tierThresholds.get("HT6"), "set on purpose after the update");
        assertEquals(149, c.tierThresholds.get("MT6"));
        assertNotBackedUp();
    }

    /** An incomplete section is not guessed at: validation rejects it, as it always has. */
    @Test
    void incompleteTierScaleIsNotMigrated() throws Exception {
        String broken = "{\"configVersion\": 1, \"tierThresholds\": %s}"
                .formatted(OLD_SCALE.replace("\"HT6\": 150.0, ", ""));
        Path file = configFile(broken);
        assertDefaultScale(loaded(file).get());
        assertEquals(broken, Files.readString(dir.resolve("config.json.broken")));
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

    @Test
    void webhookUrlIsMaskedToSchemeAndHost() {
        assertEquals("(empty)", ConfigManager.maskUrl(""));
        assertEquals("https://discord.com/***", ConfigManager.maskUrl("https://discord.com/api/webhooks/1/abc"));
        assertEquals("http://localhost:8080/***", ConfigManager.maskUrl("http://localhost:8080/hook?token=abc"));
        assertEquals("https://bot.example/***", ConfigManager.maskUrl("https://user:pass@bot.example"));
        assertEquals("https://bot.example", ConfigManager.maskUrl("https://bot.example/"));
        assertEquals("***", ConfigManager.maskUrl("https://exa mple.com/secret"), "unparsable: nothing shown");
        assertEquals("***", ConfigManager.maskUrl("not a url"));
    }
}
