package dev.pvpanalysis.core.model;

import java.util.List;
import java.util.UUID;

/**
 * Player name and equipment (armour, hotbar, offhand) at the moment a fight starts.
 *
 * @param loadout        null when unknown
 * @param healthFraction health / max health; NaN when unknown
 * @param pingMs         connection latency; negative when unknown
 */
public record PlayerSnapshot(String name, List<ItemInfo> gear, StartLoadout loadout, double healthFraction,
                             int pingMs) {
    /** A snapshot without the diagnostics. */
    public PlayerSnapshot(String name, List<ItemInfo> gear) {
        this(name, gear, null, Double.NaN, -1);
    }

    /** For a player who is not online: no gear, and the UUID stands in for the unknown name. */
    public static PlayerSnapshot offline(UUID id) {
        return new PlayerSnapshot(id.toString(), List.of());
    }

    /** True when {@code name} is only the stand-in of {@link #offline}, never a real player name. */
    public static boolean isStandInName(UUID id, String name) {
        return name == null || name.equals(id.toString());
    }
}
