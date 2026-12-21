package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.model.EndReason;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A connected group of fighting players: 1v1, 1vX or a brawl. */
public final class CombatSession {
    public final UUID id = UUID.randomUUID();
    public long startTick;
    public long startMillis;
    /** Last damage or defeat: the fight's duration excludes the idle combat-tag tail. */
    public long lastActionTick;
    public long lastActionMillis;
    /**
     * The two players of a spar; null for a rated fight. Decided when the fight starts and cleared for good when a
     * third player takes part, so nothing the players do mid-fight can turn a rated fight into a spar.
     */
    Set<UUID> sparPair;
    /** Set once; a fight that broke a rule stays void even when the gear is put away. */
    private VoidReason voidReason;
    private String voidCulprit;
    /** Set by whatever last took a participant out of a running fight. */
    EndReason endReason;
    private double tickTimeSum;
    private int tickTimes;
    private double pendingTickTimeSum;
    private int pendingTickTimes;
    final Map<UUID, ParticipantState> participants = new LinkedHashMap<>();
    final List<Defeat> defeats = new ArrayList<>();

    CombatSession(long tick, long millis) {
        startTick = lastActionTick = tick;
        startMillis = lastActionMillis = millis;
    }

    void touch(long tick, long millis) {
        lastActionTick = tick;
        lastActionMillis = millis;
        commitTickTimes();
        participants.values().forEach(p -> p.telemetry.commit());
    }

    /** @param atAction measured in the tick of the last blow */
    void tickTime(double millis, boolean atAction) {
        pendingTickTimeSum += millis;
        pendingTickTimes++;
        if (atAction) commitTickTimes();
    }

    private void commitTickTimes() {
        tickTimeSum += pendingTickTimeSum;
        tickTimes += pendingTickTimes;
        pendingTickTimeSum = 0;
        pendingTickTimes = 0;
    }

    /** Mean server tick time up to the last blow, without the idle tail; null when never measured. */
    public Double avgTickMillis() {
        // A fight over within one tick has nothing but the tick that closed it
        if (tickTimes > 0) return tickTimeSum / tickTimes;
        return pendingTickTimes > 0 ? pendingTickTimeSum / pendingTickTimes : null;
    }

    public EndReason endReason() {
        return endReason;
    }

    public long startTick() {
        return startTick;
    }

    /** A training fight between two players who agreed to it: analysed, never rated or stored. */
    public boolean isSpar() {
        return sparPair != null;
    }

    /** Why this fight has no result; null when it counts. */
    public VoidReason voidReason() {
        return voidReason;
    }

    /** The name of the player {@link #voidReason} is about. */
    public String voidCulprit() {
        return voidCulprit;
    }

    /** The first reason is kept. */
    void makeVoid(VoidReason reason, String culprit) {
        if (voidReason != null || reason == null) return;
        voidReason = reason;
        voidCulprit = culprit;
    }

    public Collection<ParticipantState> participants() {
        return participants.values();
    }

    public ParticipantState participant(UUID uuid) {
        return participants.get(uuid);
    }

    public List<Defeat> defeats() {
        return defeats;
    }

    public double durationSeconds() {
        return (lastActionTick - startTick) / 20.0;
    }

    /** Everyone this player damaged or was damaged by. */
    public Set<UUID> opponentsOf(UUID uuid) {
        Set<UUID> result = new HashSet<>(participants.get(uuid).damageTo.keySet());
        for (ParticipantState p : participants.values()) {
            if (p.damageTo.containsKey(uuid)) result.add(p.uuid);
        }
        return result;
    }

    /** True while someone who lost the connection may still come back. */
    boolean isWaiting() {
        return participants.values().stream().anyMatch(p -> p.status == ParticipantState.Status.DISCONNECTED);
    }

    /** True while two still-active players have damaged each other (in either direction). */
    boolean hasActiveConflict() {
        for (ParticipantState p : participants.values()) {
            if (p.status != ParticipantState.Status.ACTIVE) continue;
            for (UUID other : p.damageTo.keySet()) {
                ParticipantState o = participants.get(other);
                if (o != null && o.status == ParticipantState.Status.ACTIVE) return true;
            }
        }
        return false;
    }
}
