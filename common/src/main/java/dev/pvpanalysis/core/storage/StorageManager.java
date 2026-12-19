package dev.pvpanalysis.core.storage;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * players/&lt;uuid&gt;.json + fights_history.jsonl. Profiles live in memory (server thread). Writes run
 * in order on one background thread and history reads on another, so a long read never delays saving; a read first
 * waits for the writes queued before it.
 */
public final class StorageManager {
    /** Compact snake_case JSON shared by files and webhooks. */
    public static final Gson GSON = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).disableHtmlEscaping().create();
    private static final Gson PRETTY = GSON.newBuilder().setPrettyPrinting().create();

    private static final String TIMESTAMP = "\"timestamp\":";

    private final Path playersDir;
    private final Path historyFile;
    private final Path dossiersDir;
    private final Map<UUID, PlayerProfile> profiles = new HashMap<>();
    private final ExecutorService writeExecutor = thread("pvp-analysis-write");
    private final ExecutorService readExecutor = thread("pvp-analysis-read");

    public StorageManager(Path root) {
        this.playersDir = root.resolve("players");
        this.historyFile = root.resolve("fights_history.jsonl");
        this.dossiersDir = root.resolve("dossiers");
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
                .max((a, b) -> Long.compare(a.lastFightAt, b.lastFightAt)).orElse(null);
    }

    public PlayerProfile getOrCreate(UUID uuid, String name, double startElo) {
        return profiles.computeIfAbsent(uuid, id -> new PlayerProfile(id, name, startElo));
    }

    public void save(PlayerProfile p) {
        String json = PRETTY.toJson(p); // on the server thread: the profile is mutable
        Path file = playersDir.resolve(p.uuid + ".json");
        submit(() -> FileUtil.writeAtomically(file, json));
    }

    public void append(FightRecord record) {
        String line = GSON.toJson(record) + "\n";
        submit(() -> {
            Files.createDirectories(historyFile.toAbsolutePath().getParent());
            Files.writeString(historyFile, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        });
    }

    public Path dossierFile(UUID player, int days) {
        return dossiersDir.resolve(player + "_" + days + "d.json");
    }

    public void saveDossier(Path file, JsonObject dossier) {
        String json = PRETTY.toJson(dossier);
        submit(() -> FileUtil.writeAtomically(file, json));
    }

    /** The player's fights since the given time, newest first. */
    public CompletableFuture<List<FightRecord>> fightsSince(UUID player, long sinceMillis) {
        return query(player, sinceMillis, Integer.MAX_VALUE);
    }

    /** The player's latest fight, or null. */
    public CompletableFuture<FightRecord> lastFight(UUID player) {
        return query(player, 0, 1).thenApply(l -> l.isEmpty() ? null : l.get(0));
    }

    private CompletableFuture<List<FightRecord>> query(UUID player, long since, int limit) {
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
                throw new java.io.UncheckedIOException(e);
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
