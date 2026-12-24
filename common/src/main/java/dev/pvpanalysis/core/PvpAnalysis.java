package dev.pvpanalysis.core;

import com.google.gson.JsonObject;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.combat.CombatSession;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.ConfigManager;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.cost.CombatCostTracker;
import dev.pvpanalysis.core.export.DatasetExporter;
import dev.pvpanalysis.core.export.DossierBuilder;
import dev.pvpanalysis.core.export.Environment;
import dev.pvpanalysis.core.export.WebhookExporter;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.KitStats;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.rating.SoftEloCalculator;
import dev.pvpanalysis.core.reset.StatsReset;
import dev.pvpanalysis.core.spar.SparManager;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.technique.TechniqueDetector;
import dev.pvpanalysis.core.text.Format;
import dev.pvpanalysis.core.text.Texts;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

/** Wires the whole mod together for one running server. */
public final class PvpAnalysis {
    static final Duration WEBHOOK_SHUTDOWN_WAIT = Duration.ofSeconds(5);

    private static final long DAY = 86_400_000L;
    private static final int DECAY_INTERVAL_TICKS = 20 * 60 * 10;

    public final ConfigManager config;
    public final StorageManager storage;
    public final CombatSessionManager sessions;
    public final SparManager spars;
    public final StatsReset resets;
    public final WebhookExporter webhook;
    private final FightProcessor processor;
    private final LongSupplier clock;
    private final Notifier notifier;

    /**
     * @param snapshots name and gear of an online player
     * @param killLogger kills a combat logger and returns the dropped loot; only called with killOnCombatLog
     * @param notifier   chat to a player; with silentTracking on it is only used for spars, which players agree to,
     *                   and to tell a player that an admin has reset their statistics
     */
    public PvpAnalysis(Path configFile, Path dataDir, LongSupplier clock,
                       Function<UUID, PlayerSnapshot> snapshots, Function<UUID, List<ItemInfo>> killLogger,
                       Notifier notifier) throws IOException {
        this(configFile, dataDir, clock, snapshots, killLogger, notifier, null);
    }

    /** @param modVersion written into every fight record; null when unknown */
    public PvpAnalysis(Path configFile, Path dataDir, LongSupplier clock,
                       Function<UUID, PlayerSnapshot> snapshots, Function<UUID, List<ItemInfo>> killLogger,
                       Notifier notifier, String modVersion) throws IOException {
        this.clock = clock;
        this.notifier = notifier;
        config = new ConfigManager(configFile);
        config.load();
        storage = new StorageManager(dataDir);
        storage.load();
        webhook = new WebhookExporter(config::get);
        processor = new FightProcessor(new CombatCostTracker(config::get),
                (id, name) -> storage.getOrCreate(id, name, config.get().eloStart), modVersion);
        sessions = new CombatSessionManager(config::get, new TechniqueDetector(config::get), snapshots, clock,
                killLogger, this::onFightStart, this::onFightEnd, this::areSparring, this::onSparBroken);
        spars = new SparManager(config::get, clock, sessions::isEngaged, notifier);
        resets = new StatsReset(storage, sessions, spars, config::get, clock, notifier);
        recomputeAll();
        applyDecay();
    }

    public void tick(long tick) {
        sessions.tick(tick);
        spars.tick();
        // The constructor has just done tick 0
        if (tick > 0 && tick % DECAY_INTERVAL_TICKS == 0) applyDecay();
    }

    public void close() {
        sessions.closeAll();
        spars.clear();
        storage.close();
        // The fights closed just above may still be on their way
        webhook.awaitIdle(WEBHOOK_SHUTDOWN_WAIT);
    }

    /** @return an error message, or null on success */
    public String setConfig(String key, String value) {
        String error = config.set(key, value);
        if (error == null && key.startsWith("skill")) recomputeAll();
        if (error == null && key.equals("eloDecayEnabled")) applyDecay();
        return error;
    }

    private void recomputeAll() {
        for (PlayerProfile p : storage.profiles()) FightProcessor.recompute(p, config.get());
    }

    private void onFightStart(CombatSession session) {
        if (config.get().silentTracking) return;
        for (ParticipantState p : session.participants()) notifier.message(p.uuid, Texts.FIGHT_STARTED.of());
    }

    private boolean areSparring(UUID a, UUID b) {
        return spars.areSparring(a, b);
    }

    private void onSparBroken(Set<UUID> pair, CombatSession session) {
        String others = session.participants().stream().filter(p -> !pair.contains(p.uuid)).map(p -> p.name)
                .collect(Collectors.joining(", "));
        for (UUID id : pair) notifier.message(id, Texts.SPAR_BROKEN.of(others));
    }

    /** Only reads: a spar never reaches the profiles, the history or the webhook. */
    private void onSparEnd(CombatSession session) {
        PvpConfig c = config.get();
        FightProcessor.Spar spar = processor.analyzeSpar(session, c, clock.getAsLong(), storage::profile);
        for (FightRecord.Participant p : spar.record().participants) {
            notifier.sparReport(p.uuid, SparReport.of(spar.record(), p, spar.samples().get(p.uuid), c));
        }
    }

    /** Nothing of a void fight may reach the profiles, the history or the webhook. */
    private void onVoidEnd(CombatSession session) {
        // Spar messages are always sent: both players expect a report
        if (config.get().silentTracking && !session.isSpar()) return;
        for (ParticipantState p : session.participants()) {
            notifier.message(p.uuid, session.voidReason().text.of(session.voidCulprit()));
        }
    }

    private void onFightEnd(CombatSession session) {
        if (session.voidReason() != null) {
            onVoidEnd(session);
            return;
        }
        if (session.isSpar()) {
            onSparEnd(session);
            return;
        }
        PvpConfig c = config.get();
        long now = clock.getAsLong();
        FightRecord record = processor.process(session, c, now);
        storage.append(record);
        for (FightRecord.Participant p : record.participants) {
            PlayerProfile profile = storage.profile(p.uuid);
            // A new player: start counting now rather than at the next decay interval
            if (c.eloDecayEnabled && profile.lastDecayAt == 0) profile.lastDecayAt = now;
            storage.save(profile);
        }
        if (record.valid) webhook.sendFight(record);
        if (c.silentTracking) return;
        for (FightRecord.Participant p : record.participants) {
            notifier.message(p.uuid, (record.valid ? Texts.FIGHT_ENDED : Texts.FIGHT_ENDED_UNCOUNTED).of(
                    Format.signed(p.eloAfter - p.eloBefore), Format.signed(p.skillAfter - p.skillBefore)));
        }
    }

    /**
     * {@code lastDecayAt} is 0 while decay is off. The first run with decay on only sets it, so enabling decay (with
     * the command or in the file of a stopped server) is never retroactive.
     */
    private void applyDecay() {
        PvpConfig c = config.get();
        long now = clock.getAsLong();
        for (PlayerProfile p : storage.profiles()) {
            if (!c.eloDecayEnabled || p.lastDecayAt == 0) {
                long marker = c.eloDecayEnabled ? now : 0;
                if (p.lastDecayAt != marker) {
                    p.lastDecayAt = marker;
                    storage.save(p);
                }
                continue;
            }
            long from = Math.max(p.lastFightAt + c.eloDecayAfterDays * DAY, p.lastDecayAt);
            if (p.lastFightAt == 0 || now <= from) continue;
            double decayed = SoftEloCalculator.decay(p.elo, (double) (now - from) / DAY, c);
            p.lastDecayAt = now;
            if (decayed != p.elo) {
                p.elo = decayed;
                storage.save(p);
            }
        }
    }

    public PlayerReview review(PlayerProfile profile) {
        return PlayerReviewAnalyzer.analyze(profile, config.get());
    }

    public PvpTier tier(PlayerProfile profile) {
        return PvpTier.of(profile, config.get());
    }

    public List<PlayerProfile> top(boolean byElo) {
        PvpConfig c = config.get();
        Comparator<PlayerProfile> order = Comparator.comparingDouble(p -> byElo ? p.elo : p.skill);
        return storage.profiles().stream().filter(p -> p.validFights >= c.minFightsForTop)
                .sorted(order.reversed()).limit(c.topSize).toList();
    }

    public CompletableFuture<Path> exportDossier(PlayerProfile profile, int days) {
        return exportDossier(profile, days, null);
    }

    /**
     * Builds the dossier, writes it to disk and posts it to the webhook when enabled.
     *
     * @param kit only the fights with this kit; null for all of them and a summary of every kit
     */
    public CompletableFuture<Path> exportDossier(PlayerProfile profile, int days, CombatKit kit) {
        long now = clock.getAsLong();
        PvpConfig c = config.get();
        // Copied on the calling thread: the profile keeps changing while history is read
        PlayerProfile copy = kit != null ? KitStats.project(profile, kit, c)
                : StorageManager.GSON.fromJson(StorageManager.GSON.toJson(profile), PlayerProfile.class);
        // Worked out from the full profile: the projection of a kit no longer knows it
        PvpTier overallTier = kit == null ? null : PlayerReviewAnalyzer.coachingTier(profile, c);
        PlayerReview review = PlayerReviewAnalyzer.analyze(copy, kit, overallTier, c);
        DossierBuilder.Kits kits = kit != null ? DossierBuilder.Kits.only(kit, copy, c)
                : DossierBuilder.Kits.summary(copy, c);
        return storage.fightsSince(profile.uuid, now - days * DAY).thenApply(fights -> {
            JsonObject dossier = DossierBuilder.build(copy, fights, days, now, review, kits);
            Path file = storage.dossierFile(copy.uuid, days, kit);
            storage.saveDossier(file, dossier);
            webhook.sendDossier(dossier);
            return file;
        }).whenComplete((f, e) -> {
            if (e != null) Constants.LOG.error("Dossier export failed", e);
        });
    }

    /** Saves an anonymous copy of the history; the result is null when there are no fights. */
    public CompletableFuture<DatasetExporter.Result> exportDataset(Environment env) {
        long now = clock.getAsLong();
        return storage.exportDataset(DatasetExporter.metadata(env, config.get(), now), now);
    }
}
