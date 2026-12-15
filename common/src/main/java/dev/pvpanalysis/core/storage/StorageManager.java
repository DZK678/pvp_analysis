package dev.pvpanalysis.core.storage;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.model.FightRecord;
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
 * players/&lt;uuid&gt;.json + fights_history.jsonl. Profiles live in memory (server thread); all disk work runs
 * in order on one background thread.
 */
public final class StorageManager {
    /** Compact snake_case JSON shared by files and webhooks. */
    public static final Gson GSON = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).disableHtmlEscaping().create();
    private static final Gson PRETTY = GSON.newBuilder().setPrettyPrinting().create();

    private final Path playersDir;
    private final Path historyFile;
    private final Path dossiersDir;
    private final Map<UUID, PlayerProfile> profiles = new HashMap<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pvp-analysis-io");
        t.setDaemon(true);
        return t;
    });

    public StorageManager(Path root) {
        this.playersDir = root.resolve("players");
        this.historyFile = root.resolve("fights_history.jsonl");
        this.dossiersDir = root.resolve("dossiers");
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
                profiles.put(p.uuid, p);
            } catch (IOException | RuntimeException e) {
                Constants.LOG.error("Corrupt profile {}: {}", f, e.getMessage());
                Files.move(f, f.resolveSibling(f.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
            }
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
        return CompletableFuture.supplyAsync(() -> {
            List<FightRecord> result = new ArrayList<>();
            try {
                ReverseLines.read(historyFile, line -> {
                    FightRecord r = parse(line);
                    if (r == null) return true;
                    if (r.timestamp < since) return false;
                    if (line.contains(needle) && r.participant(player) != null) result.add(r);
                    return result.size() < limit;
                });
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return result;
        }, io);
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
        io.execute(() -> {
            try {
                task.run();
            } catch (IOException e) {
                Constants.LOG.error("PvP data could not be written", e);
            }
        });
    }

    /** Waits for queued writes. */
    public void close() {
        io.shutdown();
        try {
            if (!io.awaitTermination(30, TimeUnit.SECONDS)) Constants.LOG.error("PvP data was not fully written");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
