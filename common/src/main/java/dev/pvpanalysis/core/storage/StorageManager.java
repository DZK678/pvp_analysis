package dev.pvpanalysis.core.storage;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.export.DatasetExporter;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.KitClassifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

/**
 * players/&lt;uuid&gt;.json + fights_history.jsonl, backups/ of them from full resets and exports/ of anonymous
 * datasets. Profiles live in memory (server thread). Writes run in order on one background thread and history reads on
 * another, so a long read never delays saving; a read first waits for the writes queued before it.
 */
public final class StorageManager {
    /** Compact snake_case JSON shared by files and webhooks. */
    public static final Gson GSON = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).disableHtmlEscaping().create();
    private static final Gson PRETTY = GSON.newBuilder().setPrettyPrinting().create();

    private static final String TIMESTAMP = "\"timestamp\":";

    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    /** A history read that takes longer than this makes a full reset fail. */
    private static final int READ_TIMEOUT_SECONDS = 10;

    private final Path playersDir;
    private final Path historyFile;
    private final Path dossiersDir;
    private final Path backupsDir;
    private final Path exportsDir;
    private final Map<UUID, PlayerProfile> profiles = new HashMap<>();
    private final ExecutorService writeExecutor = thread("pvp-analysis-write");
    private final ExecutorService readExecutor = thread("pvp-analysis-read");

    public StorageManager(Path root) {
        this.playersDir = root.resolve("players");
        this.historyFile = root.resolve("fights_history.jsonl");
        this.dossiersDir = root.resolve("dossiers");
        this.backupsDir = root.resolve("backups");
        this.exportsDir = root.resolve("exports");
    }

    private static ExecutorService thread(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    /** Loads all profiles. Unreadable files are renamed to *.corrupt instead of being overwritten later. */
    public void load() throws IOException {
        Files.createDirectories(playersDir);
        List<Path> files;
        try (Stream<Path> stream = Files.list(playersDir)) {
            files = stream.filter(f -> f.toString().endsWith(".json")).toList();
        }
        for (Path f : files) {
            try {
                PlayerProfile p = GSON.fromJson(Files.readString(f), PlayerProfile.class);
                if (p == null || p.uuid == null || p.name == null || p.samples == null) {
                    throw new IllegalArgumentException("incomplete profile");
                }
                migrate(p);
                profiles.put(p.uuid, p);
            } catch (IOException | RuntimeException e) {
                Constants.LOG.error("Corrupt profile {}: {}", f, e.getMessage());
                try {
                    Files.move(f, f.resolveSibling(f.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException moveError) {
                    Constants.LOG.error("Corrupt profile {} could not be renamed", f, moveError);
                }
            }
        }
        backfillKits();
    }

    /** Brings a profile from an older file format up to date. */
    private static void migrate(PlayerProfile p) {
        if (p.schemaVersion < 1) {
            // Before the version field the marker was not saved reliably; decay starts counting from now
            p.lastDecayAt = 0;
            p.schemaVersion = 1;
        }
        if (p.schemaVersion < 2) {
            // Repeat opponents used to be the only reason for a weight below 1
            for (FightSample s : p.samples) s.repeat = s.weight < 1;
            p.schemaVersion = 2;
        }
        // Versions 3 and 4 need the history: see backfillKits
    }

    /**
     * Versions 3 and 4: works out the kit, outcome and techniques of every sample of an older profile again, from its
     * fight. Version 3 added the three fields, version 4 changed the rules of {@link KitClassifier}. A sample whose
     * fight is no longer in the history keeps what it has. Runs in {@link #load}, before anything is queued on the
     * executors, so the history can be read right here.
     *
     * <p>This is the only read of the history that does not go through {@link #query}. It cannot leak fights from
     * before a reset: it only fills samples the profile still has, and a reset removes those.
     */
    private void backfillKits() {
        List<PlayerProfile> old = profiles.values().stream()
                .filter(p -> p.schemaVersion < PlayerProfile.SCHEMA_VERSION).toList();
        if (old.isEmpty()) return;
        // Fight time to player to samples. Both times are the same clock reading, so they are equal
        Map<Long, Map<UUID, FightSample>> wanted = new HashMap<>();
        int samples = 0;
        for (PlayerProfile p : old) {
            for (FightSample s : p.samples) {
                if (s.timestamp <= 0) continue;
                wanted.computeIfAbsent(s.timestamp, t -> new HashMap<>()).put(p.uuid, s);
                samples++;
            }
        }
        if (samples > 0) {
            long started = System.nanoTime();
            int[] matched = {0};
            long oldest = wanted.keySet().stream().mapToLong(Long::longValue).min().orElseThrow();
            try {
                ReverseLines.read(historyFile, line -> {
                    long time = timestampOf(line);
                    // Unknown and too old times go through the full parse, like in query
                    if (time >= oldest && !wanted.containsKey(time)) return true;
                    FightRecord r = parse(line);
                    if (r == null) return true;
                    if (r.timestamp < oldest) return false;
                    matched[0] += describeSamples(r, wanted.getOrDefault(r.timestamp, Map.of()));
                    return true;
                });
            } catch (IOException e) {
                // The version stays, so the next start reads all of them again
                Constants.LOG.error("PvP kits of older fights could not be read, trying again on the next start", e);
                return;
            }
            Constants.LOG.info("PvP kits: {} older fight samples, {} found in the history, {} ms", samples, matched[0],
                    (System.nanoTime() - started) / 1_000_000);
        }
        for (PlayerProfile p : old) {
            p.schemaVersion = PlayerProfile.SCHEMA_VERSION;
            save(p);
        }
    }

    /** @return how many samples this fight described */
    private static int describeSamples(FightRecord r, Map<UUID, FightSample> samples) {
        int described = 0;
        for (FightRecord.Participant p : r.participants) {
            FightSample s = p == null || p.uuid == null ? null : samples.get(p.uuid);
            if (s == null) continue;
            try {
                KitClassifier.describe(s, p);
                described++;
            } catch (RuntimeException e) {
                Constants.LOG.warn("Fight {} has unusable data, its kit stays unknown", r.fightId);
            }
        }
        return described;
    }

    public Collection<PlayerProfile> profiles() {
        return profiles.values();
    }

    public PlayerProfile profile(UUID uuid) {
        return profiles.get(uuid);
    }

    public PlayerProfile findByName(String name) {
        // Names can be reused after a rename: prefer the most recently seen fighter
        return profiles.values().stream().filter(p -> p.name.equalsIgnoreCase(name))
                .max(Comparator.comparingLong(p -> Math.max(p.lastFightAt, p.resetAt))).orElse(null);
    }

    /** By UUID or by name; null when there is no such profile. */
    public PlayerProfile find(String nameOrUuid) {
        try {
            return profiles.get(UUID.fromString(nameOrUuid));
        } catch (IllegalArgumentException e) {
            return findByName(nameOrUuid);
        }
    }

    public PlayerProfile getOrCreate(UUID uuid, String name, double startElo) {
        return profiles.computeIfAbsent(uuid, id -> new PlayerProfile(id, name, startElo));
    }

    public void save(PlayerProfile p) {
        String json = PRETTY.toJson(p); // on the server thread: the profile is mutable
        Path file = playersDir.resolve(p.uuid + ".json");
        submit(() -> FileUtil.writeAtomically(file, json));
    }

    /** Replaces the profile with a new one; earlier fights stay in the file but are hidden from this player's reads. */
    public void reset(UUID uuid, String name, double startElo, long now) {
        PlayerProfile fresh = new PlayerProfile(uuid, name, startElo);
        fresh.resetAt = now;
        profiles.put(uuid, fresh);
        save(fresh);
    }

    /**
     * Moves all profiles and the history to a new backup folder. Blocks until everything queued before is written, so
     * the backup is complete and nothing old is written after it. When it throws, nothing has changed.
     *
     * @return the backup folder
     */
    public Path resetAll(long now) throws IOException {
        // Windows cannot move a file that is being read. Waited for here, not on the write thread, which must
        // never depend on reads; no new read can start, because this is the thread that starts them
        await(CompletableFuture.runAsync(() -> { }, readExecutor), READ_TIMEOUT_SECONDS);
        CompletableFuture<Path> moved = new CompletableFuture<>();
        writeExecutor.execute(() -> {
            try {
                moved.complete(moveToBackup(now));
            } catch (IOException | RuntimeException e) {
                moved.completeExceptionally(e);
            }
        });
        // No timeout: giving up would leave a move that may still happen
        Path backup = await(moved, 0);
        profiles.clear();
        return backup;
    }

    private Path moveToBackup(long now) throws IOException {
        Files.createDirectories(backupsDir);
        Path backup = unused(backupsDir, "reset-", now, "");
        Files.createDirectory(backup);
        Path players = backup.resolve(playersDir.getFileName());
        boolean hadPlayers = Files.exists(playersDir);
        if (hadPlayers) Files.move(playersDir, players);
        try {
            if (Files.exists(historyFile)) Files.move(historyFile, backup.resolve(historyFile.getFileName()));
        } catch (IOException | RuntimeException e) {
            if (hadPlayers) Files.move(players, playersDir);
            throw e;
        }
        return backup;
    }

    /** A path named after the server time that does not exist yet. */
    private static Path unused(Path dir, String prefix, long now, String suffix) {
        String name = prefix + FILE_TIME.format(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()));
        Path path = dir.resolve(name + suffix);
        for (int i = 2; Files.exists(path); i++) path = dir.resolve(name + "-" + i + suffix);
        return path;
    }

    /** @param seconds 0 waits as long as it takes */
    private static <T> T await(CompletableFuture<T> future, int seconds) throws IOException {
        try {
            return seconds == 0 ? future.join() : future.get(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } catch (TimeoutException e) {
            throw new IOException("a history read is still running", e);
        } catch (ExecutionException | CompletionException e) {
            throw new IOException(e.getCause());
        }
    }

    public void append(FightRecord record) {
        String line = GSON.toJson(record) + "\n";
        submit(() -> {
            Files.createDirectories(historyFile.toAbsolutePath().getParent());
            Files.writeString(historyFile, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        });
    }

    /** @param kit null for the general dossier; a kit has a file of its own */
    public Path dossierFile(UUID player, int days, CombatKit kit) {
        return dossiersDir.resolve(player + "_" + days + "d" + (kit == null ? "" : "_" + kit.key) + ".json");
    }

    public void saveDossier(Path file, JsonObject dossier) {
        String json = PRETTY.toJson(dossier);
        submit(() -> FileUtil.writeAtomically(file, json));
    }

    /**
     * Writes an anonymous copy of the whole history, including fights from before a player's reset.
     *
     * @return null when there are no fights
     */
    public CompletableFuture<DatasetExporter.Result> exportDataset(JsonObject metadata, long now) {
        // Taken on the write thread, so it is the end of a line
        CompletableFuture<Long> size = CompletableFuture.supplyAsync(() -> {
            try {
                return Files.exists(historyFile) ? Files.size(historyFile) : 0L;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, writeExecutor);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return DatasetExporter.export(historyFile, size.join(),
                        unused(exportsDir, "dataset-", now, ".jsonl"), metadata);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, readExecutor);
    }

    /** The player's fights since the given time, but not from before a reset, newest first. */
    public CompletableFuture<List<FightRecord>> fightsSince(UUID player, long sinceMillis) {
        return query(player, sinceMillis, Integer.MAX_VALUE);
    }

    /** The player's latest fight since a reset, or null. */
    public CompletableFuture<FightRecord> lastFight(UUID player) {
        return query(player, 0, 1).thenApply(l -> l.isEmpty() ? null : l.get(0));
    }

    private CompletableFuture<List<FightRecord>> query(UUID player, long from, int limit) {
        PlayerProfile profile = profiles.get(player);
        long since = profile == null || profile.resetAt == 0 ? from : Math.max(from, profile.resetAt + 1);
        String needle = player.toString();
        CompletableFuture<Void> written = CompletableFuture.runAsync(() -> { }, writeExecutor);
        return CompletableFuture.supplyAsync(() -> {
            written.join();
            List<FightRecord> result = new ArrayList<>();
            try {
                ReverseLines.read(historyFile, line -> {
                    // Most lines are other players' fights: skip them without parsing. An unknown or too old
                    // timestamp still goes through the full parse, which decides whether to stop
                    if (!line.contains(needle) && (since <= 0 || timestampOf(line) >= since)) return true;
                    FightRecord r = parse(line);
                    if (r == null) return true;
                    if (r.timestamp < since) return false;
                    if (r.participant(player) != null) result.add(r);
                    return result.size() < limit;
                });
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return result;
        }, readExecutor);
    }

    /** The fight's timestamp without parsing the line, or -1 when it is missing or cut off. */
    static long timestampOf(String line) {
        int start = line.indexOf(TIMESTAMP);
        if (start < 0) return -1;
        start += TIMESTAMP.length();
        int end = start;
        while (end < line.length() && Character.isDigit(line.charAt(end))) end++;
        if (end == line.length() || line.charAt(end) != ',' && line.charAt(end) != '}') return -1;
        try {
            return Long.parseLong(line, start, end, 10);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static FightRecord parse(String line) {
        try {
            FightRecord r = GSON.fromJson(line, FightRecord.class);
            return r == null || r.participants == null ? null : r;
        } catch (RuntimeException e) {
            return null; // e.g. a line truncated by a crash
        }
    }

    private interface IoTask {
        void run() throws IOException;
    }

    private void submit(IoTask task) {
        writeExecutor.execute(() -> {
            try {
                task.run();
            } catch (IOException e) {
                Constants.LOG.error("PvP data could not be written", e);
            }
        });
    }

    /** Waits for queued reads, which may still write a dossier, and then for queued writes. */
    public void close() {
        stop(readExecutor, 10, "PvP history reads did not finish");
        stop(writeExecutor, 30, "PvP data was not fully written");
    }

    private static void stop(ExecutorService executor, int seconds, String failure) {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(seconds, TimeUnit.SECONDS)) Constants.LOG.error(failure);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
