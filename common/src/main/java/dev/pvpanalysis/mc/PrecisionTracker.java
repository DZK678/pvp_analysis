package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.LatencyProbe;
import dev.pvpanalysis.core.combat.PositionHistory;
import dev.pvpanalysis.core.model.HitReach;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The latency and the recent positions of everyone in combat, to measure hits by what the players saw. Diagnostics
 * only: no hit is changed or judged by it, and positions never leave this class.
 */
final class PrecisionTracker {
    private static final int PROBE_INTERVAL_TICKS = 10;

    private static final class Track {
        final PositionHistory positions = new PositionHistory();
        ResourceKey<Level> dimension;
        /** The first tick to send the next probe in. */
        long nextProbe = Long.MIN_VALUE;
    }

    /** One for each running combat tag. */
    private final Map<UUID, Track> tracks = new HashMap<>();

    /** The player's combat tag starts now: nothing measured before belongs to this fight. */
    Track start(ServerPlayer p) {
        LatencyProbe probe = probe(p);
        if (probe != null) probe.reset();
        Track track = new Track();
        tracks.put(p.getUUID(), track);
        return track;
    }

    /** Once at the end of every server tick, after the combat tags of this tick have been settled. */
    void tick(ServerPlayer p, PvpAnalysis core) {
        UUID id = p.getUUID();
        if (!p.isAlive() || !core.sessions.isInCombat(id)) {
            tracks.remove(id);
            return;
        }
        Track track = tracks.get(id);
        if (track == null) track = start(p); // back from a lost connection
        long now = core.sessions.now();
        if (p.level().dimension() != track.dimension) track.positions.clear();
        track.dimension = p.level().dimension();
        track.positions.record(now, p.getX(), p.getY(), p.getZ(), p.getBbWidth(), p.getBbHeight());
        LatencyProbe probe = probe(p);
        if (probe == null) return;
        double[] samples = probe.drain();
        if (!core.config.get().measureLatency) return;
        for (double ms : samples) core.sessions.onRtt(id, ms);
        if (now < track.nextProbe) return;
        track.nextProbe = now + PROBE_INTERVAL_TICKS;
        // Vanilla has just stopped holding packets back for the tick, so this one leaves at once
        p.connection.send(new ClientboundPingPacket(probe.sent(System.nanoTime())));
    }

    /** The player is somewhere else without having moved there. */
    void teleported(UUID player) {
        Track track = tracks.get(player);
        if (track != null) track.positions.clear();
    }

    void remove(UUID player) {
        tracks.remove(player);
    }

    void clear() {
        tracks.clear();
    }

    /** @param distance the distance as the server sees it */
    HitReach reach(ServerPlayer attacker, ServerPlayer victim, double distance, boolean rewind) {
        return new HitReach(distance, rewind ? seen(attacker, victim) : Double.NaN,
                rewind ? seen(victim, attacker) : Double.NaN,
                attacker.entityInteractionRange(), victim.entityInteractionRange());
    }

    /**
     * From the viewer's eyes to where their client showed the target when it sent what arrives now. The viewer is not
     * rewound: a client reports its movement at the end of each tick, so the server's position is the one it acted
     * from.
     */
    private double seen(ServerPlayer viewer, ServerPlayer target) {
        LatencyProbe probe = probe(viewer);
        Track track = tracks.get(target.getUUID());
        if (probe == null || track == null || viewer.level().dimension() != track.dimension) return Double.NaN;
        Vec3 eye = viewer.getEyePosition();
        return track.positions.distance(eye.x, eye.y, eye.z, PositionHistory.viewTicksBack(probe.rttMs()));
    }

    private static LatencyProbe probe(ServerPlayer p) {
        return p.connection instanceof CombatConnection c ? c.pvpAnalysis$latency() : null;
    }
}
