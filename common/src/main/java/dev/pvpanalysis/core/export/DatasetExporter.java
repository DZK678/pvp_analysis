package dev.pvpanalysis.core.export;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.storage.FileUtil;
import dev.pvpanalysis.core.storage.StorageManager;

import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * An anonymous copy of fights_history.jsonl for calibrating the formulas offline: a metadata line, then one fight per
 * line. Names are removed and every UUID becomes a pseudonym that is the same throughout one file and means nothing in
 * another. Fight ids are numbered and times count from the first fight, because both would lead back to the players
 * through a webhook log or a server log.
 */
public final class DatasetExporter {
    /** Raised when the layout of the file changes. */
    private static final int DATASET_VERSION = 4;
    /** Elo goes out rounded to this step: an exact value is as good as a fingerprint against a leaderboard. */
    static final int ELO_STEP = 10;
    private static final List<String> ELO_FIELDS = List.of("elo_before", "elo_after");
    private static final Pattern UUID_TEXT =
            Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    /**
     * The settings that shape scores and records, as named in the config file. A list of what is allowed, so a new
     * private setting (the webhook has a token) cannot slip into a file meant for sharing.
     */
    static final List<String> BALANCE_SETTINGS = List.of(
            "combatTimeoutSeconds", "killOnCombatLog", "combatLogGraceSeconds", "ignoreTimeoutCombatLog",
            "combatLogMinDamage", "minMutualDamage", "minOneSidedDamage", "minFightSeconds", "afkSeconds",
            "repeatOpponentCooldownMinutes", "repeatFightSkillWeight", "ignoreOpGear", "ignoreFakePlayers",
            "maxWeaponAttackDamage",
            "skillWindow", "skillWeights", "quickFightMinWeight", "fullFightSeconds", "fullFightHits",
            "minFightsForConsistency", "outlierFightWeight", "armorTradeWeight", "opponentMinFights",
            "opponentFullFights", "opponentCeilingMargin", "weakOpponentWeight", "minFightsForTier", "tierThresholds",
            "efficiencyCostReference",
            "eloStart", "eloKWin", "eloKLoss", "maxEloLoss", "gearPenaltyEnabled", "gearPenaltyMax",
            "eloDecayEnabled", "eloDecayAfterDays", "eloDecayPerDay",
            "techniques", "spearItemPatterns", "healWasteHealthFraction",
            "enchantLevelValue", "armorWearPointValue", "defaultItemValue", "itemValues");

    private DatasetExporter() {
    }

    public record Result(Path file, int fights, int players) {
    }

    /** The first line of the file, without the counts. Copies the config, so it can be used on another thread. */
    public static JsonObject metadata(Environment env, PvpConfig config, long now) {
        JsonObject m = new JsonObject();
        m.addProperty("record", "metadata");
        m.addProperty("dataset_version", DATASET_VERSION);
        // The day only: the exact moment would match a server log
        m.addProperty("exported_at", LocalDate.ofInstant(Instant.ofEpochMilli(now), ZoneOffset.UTC).toString());
        m.addProperty("mod_version", env.modVersion());
        m.addProperty("loader", env.loader());
        m.addProperty("loader_version", env.loaderVersion());
        m.addProperty("minecraft_version", env.minecraftVersion());
        m.addProperty("time_unit", "ms since the first fight");
        m.addProperty("elo_step", ELO_STEP);
        // Matches the fights judged by exactly these settings
        m.addProperty("balance_config_hash", balanceHash(config));
        m.add("config", balanceSettings(config));
        return m;
    }

    /** Named as in the config file, so the block can be pasted into one. */
    private static JsonObject balanceSettings(PvpConfig config) {
        JsonObject all = new Gson().toJsonTree(config).getAsJsonObject();
        JsonObject balance = new JsonObject();
        for (String key : BALANCE_SETTINGS) balance.add(key, all.get(key));
        return balance;
    }

    /**
     * The first 12 hex digits of the SHA-256 of {@link #BALANCE_SETTINGS}: fights with the same hash were judged by
     * the same rules. Webhook, permission and other private settings do not change it, nor does the order of keys.
     */
    public static String balanceHash(PvpConfig config) {
        String canonical = sorted(balanceSettings(config)).toString();
        return HexFormat.of().formatHex(sha256().digest(canonical.getBytes(StandardCharsets.UTF_8))).substring(0, 12);
    }

    private static JsonElement sorted(JsonElement e) {
        if (!e.isJsonObject()) return e;
        JsonObject result = new JsonObject();
        new TreeMap<>(e.getAsJsonObject().asMap()).forEach((k, v) -> result.add(k, sorted(v)));
        return result;
    }

    /**
     * Reads the history twice, line by line, so its size does not matter: first to learn who is in it, then to write.
     *
     * @param bytes how much of the history to read; fights appended later stay out of both passes
     * @return null when there are no fights, and then no file either
     */
    public static Result export(Path history, long bytes, Path file, JsonObject metadata) throws IOException {
        Set<String> players = new HashSet<>();
        int[] fights = {0};
        long[] start = {Long.MAX_VALUE};
        forEachFight(history, bytes, fight -> {
            fights[0]++;
            for (String key : TIMES) {
                if (timeOf(fight, key) > 0) start[0] = Math.min(start[0], timeOf(fight, key));
            }
            UUID_TEXT.matcher(fight.toString()).results().forEach(m -> players.add(normal(m.group())));
        });
        if (fights[0] == 0) return null;
        Map<String, String> pseudonyms = pseudonyms(players);

        metadata.addProperty("fights", fights[0]);
        metadata.addProperty("players", players.size());
        FileUtil.writeAtomically(file, out -> {
            out.write(metadata + "\n");
            int[] number = {0};
            forEachFight(history, bytes, fight -> {
                JsonObject line = new JsonObject();
                line.addProperty("fight_id", String.format(Locale.ROOT, "f_%05d", ++number[0]));
                fight.asMap().forEach(line::add);
                for (String key : TIMES) {
                    if (timeOf(fight, key) > 0) line.addProperty(key, timeOf(fight, key) - start[0]);
                }
                // On the text, so UUIDs are found wherever they are: values, keys of damage_to, fields added later
                out.write(UUID_TEXT.matcher(line.toString())
                        .replaceAll(m -> pseudonyms.get(normal(m.group()))) + "\n");
            });
        });
        return new Result(file, fights[0], players.size());
    }

    private static final List<String> TIMES = List.of("started_at", "timestamp");

    private static long timeOf(JsonObject fight, String key) {
        return fight.has(key) ? fight.get(key).getAsLong() : 0;
    }

    private static String normal(String uuid) {
        return uuid.toLowerCase(Locale.ROOT);
    }

    /**
     * Numbers the players in the order of their salted hashes. The salt is used once and never kept, so neither the
     * number nor the order says anything about the UUID or about who fought first.
     */
    private static Map<String, String> pseudonyms(Set<String> players) {
        byte[] salt = new byte[32];
        new SecureRandom().nextBytes(salt);
        TreeMap<String, String> byHash = new TreeMap<>();
        for (String id : players) byHash.put(hash(salt, id), id);
        Map<String, String> result = new HashMap<>();
        for (String id : byHash.values()) {
            result.put(id, String.format(Locale.ROOT, "p_%03d", result.size() + 1));
        }
        return result;
    }

    private static String hash(byte[] salt, String id) {
        MessageDigest sha = sha256();
        sha.update(salt);
        return HexFormat.of().formatHex(sha.digest(id.getBytes(StandardCharsets.UTF_8)));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java platform has SHA-256
        }
    }

    private interface FightVisitor {
        void visit(JsonObject fight) throws IOException;
    }

    /** Every readable fight, oldest first, already without its id and the names. */
    private static void forEachFight(Path history, long bytes, FightVisitor visitor) throws IOException {
        if (!Files.exists(history)) return;
        // Not Files.newBufferedReader: it fails on a byte that is not UTF-8, e.g. in a line cut off by a crash
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new Limited(Files.newInputStream(history), bytes), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                JsonObject fight = parse(line);
                if (fight != null) visitor.visit(fight);
            }
        }
    }

    /** The line as it is, so fields an older version did not have stay absent. Null when it is broken. */
    private static JsonObject parse(String line) {
        try {
            JsonObject fight = JsonParser.parseString(line).getAsJsonObject();
            FightRecord checked = StorageManager.GSON.fromJson(fight, FightRecord.class);
            if (checked.participants == null || checked.participants.isEmpty()) return null;
            fight.remove("fight_id");
            for (JsonElement e : fight.getAsJsonArray("participants")) {
                JsonObject p = e.getAsJsonObject();
                p.remove("name");
                UUID.fromString(p.get("uuid").getAsString());
                for (String key : ELO_FIELDS) {
                    if (p.has(key)) p.addProperty(key, roundElo(p.get(key).getAsDouble()));
                }
            }
            return fight;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** To the nearest {@link #ELO_STEP}; fights_history.jsonl keeps the exact value. */
    static long roundElo(double elo) {
        return Math.round(elo / ELO_STEP) * ELO_STEP;
    }

    /** The first bytes of a file that may still grow. */
    private static final class Limited extends FilterInputStream {
        private long left;

        Limited(InputStream in, long left) {
            super(in);
            this.left = left;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) return -1;
            int b = super.read();
            if (b >= 0) left--;
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (left <= 0) return -1;
            int n = super.read(buffer, offset, (int) Math.min(length, left));
            if (n > 0) left -= n;
            return n;
        }
    }
}
