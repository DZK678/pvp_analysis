package dev.pvpanalysis.core.reset;

import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.spar.SparManager;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.text.Texts;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** {@code /pvp reset}: starts one player or the whole server over. Server-thread only. */
public final class StatsReset {
    public static final int CONFIRM_SECONDS = 30;

    /** @param backup the folder that now holds the old data */
    public record Summary(int profiles, Path backup) {
    }

    private final StorageManager storage;
    private final CombatSessionManager sessions;
    private final SparManager spars;
    private final Supplier<PvpConfig> config;
    private final LongSupplier clock;
    private final Notifier notifier;
    /** Who asked to reset everyone, and when. */
    private final Map<String, Long> requests = new HashMap<>();

    public StatsReset(StorageManager storage, CombatSessionManager sessions, SparManager spars,
                      Supplier<PvpConfig> config, LongSupplier clock, Notifier notifier) {
        this.storage = storage;
        this.sessions = sessions;
        this.spars = spars;
        this.config = config;
        this.clock = clock;
        this.notifier = notifier;
    }

    /**
     * Forgets the player's rating, fights, cooldowns (also those opponents have with them), spar and running fight.
     * The shared history file is left alone: reads for this player start at the reset.
     */
    public void resetPlayer(UUID player, String name) {
        Set<UUID> dropped = sessions.discard(player);
        dropped.remove(player);
        tellFightDropped(dropped);
        spars.end(player);
        storage.reset(player, name, config.get().eloStart, clock.getAsLong());
        for (PlayerProfile p : storage.profiles()) {
            if (p.opponentCooldowns.remove(player) != null) storage.save(p);
        }
        // Ignores silentTracking: the player has to know why the statistics are gone
        notifier.message(player, Texts.RESET_NOTICE.of());
    }

    /**
     * First step of resetting everyone; changes nothing yet.
     *
     * @return how many profiles there are
     */
    public int requestAll(String admin) {
        requests.put(admin, clock.getAsLong());
        return storage.profiles().size();
    }

    /**
     * Second step: moves all data to a backup folder and starts over.
     *
     * @return null when this admin has not asked within {@link #CONFIRM_SECONDS}
     * @throws IOException the backup failed and nothing was changed
     */
    public Summary confirmAll(String admin) throws IOException {
        Long asked = requests.remove(admin);
        if (asked == null || clock.getAsLong() - asked >= CONFIRM_SECONDS * 1000L) return null;
        int profiles = storage.profiles().size();
        Path backup = storage.resetAll(clock.getAsLong());
        requests.clear();
        tellFightDropped(sessions.discardAll());
        spars.endAll();
        return new Summary(profiles, backup);
    }

    private void tellFightDropped(Set<UUID> players) {
        if (config.get().silentTracking) return;
        for (UUID id : players) notifier.message(id, Texts.RESET_FIGHT_DROPPED.of());
    }
}
