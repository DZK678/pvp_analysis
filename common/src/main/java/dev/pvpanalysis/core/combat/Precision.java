package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.HitReach;

import java.util.Arrays;

/**
 * The part of {@link Telemetry} about the connection and the precision of the melee: round trip time, swings, sprint
 * resets and distances. Swings follow its idle tail rule; what comes with a damaging hit, and the round trip time,
 * count at once. Nothing outside the record reads any of it.
 */
final class Precision {
    /** About 34 minutes of combat; in a longer fight the oldest samples leave the median and the percentile. */
    static final int MAX_RTT_SAMPLES = 4096;
    private static final int RTT_STEP = 25;
    private static final int JITTER_STEP = 5;
    /** Vanilla gives sprint knockback only above this attack charge. */
    private static final double CHARGED = 0.9;
    static final int SPRINT_SEQUENCE_TICKS = 60;
    /** What a reach may be exceeded by before it means something. */
    static final double REACH_MARGIN = 0.3;
    private static final long NEVER = Long.MIN_VALUE / 2;
    private static final int TICK_MS = 50;

    /** A ring once it is full: then {@code rttNext} is also the oldest sample. */
    private double[] rtts = new double[16];
    private int rttKept;
    private int rttNext;
    private int rttSamples;
    private double jitterSum;
    private int jitters;
    /** NaN when the next sample follows none. */
    private double previousRtt = Double.NaN;
    private long rttTick = NEVER;

    private int attacks;
    private int pendingAttacks;
    private int misses;
    private int pendingMisses;

    private int chances;
    private int resets;
    private int timedResets;
    private long resetTicks;
    /** An earlier hit has ended the sprint on the server. */
    private boolean armed;
    private long hitTick = NEVER;
    /** The first start of a sprint since that hit. */
    private long startTick = NEVER;
    /** What the last direct hit has added, for the crit that is reported after it. */
    private boolean lastChance;
    private boolean lastReset;
    private long lastResetTicks = NEVER;

    private int distanceHits;
    private double distanceSum;
    private int rewoundHits;
    private double rewoundSum;
    private int beyondReach;
    private int asymmetryHits;
    private double asymmetrySum;
    private int outranging;

    // ---- Round trip time ----

    void rtt(double millis, long tick) {
        if (!Double.isNaN(previousRtt)) {
            jitterSum += Math.abs(millis - previousRtt);
            jitters++;
        }
        previousRtt = millis;
        rttTick = tick;
        rttSamples++;
        keep(millis);
    }

    private void keep(double millis) {
        if (rttKept == rtts.length && rttKept < MAX_RTT_SAMPLES) {
            rtts = Arrays.copyOf(rtts, Math.min(rttKept * 2, MAX_RTT_SAMPLES)); // not a ring yet: in order
            rttNext = rttKept;
        }
        rtts[rttNext] = millis;
        rttNext = (rttNext + 1) % rtts.length;
        rttKept = Math.min(rttKept + 1, rtts.length);
    }

    /** The kept samples, oldest first. */
    private double[] keptRtts() {
        double[] result = new double[rttKept];
        int oldest = Math.floorMod(rttNext - rttKept, rtts.length);
        for (int i = 0; i < rttKept; i++) result[i] = rtts[(oldest + i) % rtts.length];
        return result;
    }

    // ---- Swings ----

    void attack(boolean atAction) {
        pendingAttacks++;
        if (atAction) commit();
    }

    void miss(boolean atAction) {
        pendingMisses++;
        if (atAction) commit();
    }

    void missTakenBack() {
        // The latest miss is among the pending ones whenever there are any
        if (pendingMisses > 0) pendingMisses--;
        else if (misses > 0) misses--;
    }

    // ---- Direct hits ----

    void sprintStarted(long tick) {
        if (startTick == NEVER) startTick = tick;
    }

    void directHit(double charge, boolean sprint, HitReach reach, long tick) {
        boolean goesOn = tick - hitTick <= SPRINT_SEQUENCE_TICKS;
        lastChance = charge > CHARGED && armed && goesOn;
        lastReset = lastChance && sprint;
        lastResetTicks = lastReset && startTick != NEVER ? startTick - hitTick : NEVER;
        if (lastChance) chances++;
        if (lastReset) resets++;
        if (lastResetTicks != NEVER) {
            timedResets++;
            resetTicks += lastResetTicks;
        }
        if (sprint) armed = true;
        else if (!goesOn) armed = false;
        hitTick = tick;
        startTick = NEVER;
        distances(reach);
    }

    /**
     * The last direct hit was a crit, which is no attempt at a sprint hit. In vanilla it cannot be a sprint hit
     * either, but another mod may allow both.
     */
    void crit(long tick) {
        if (tick != hitTick) return;
        if (lastChance) chances--;
        if (lastReset) resets--;
        if (lastResetTicks != NEVER) {
            timedResets--;
            resetTicks -= lastResetTicks;
        }
        forgetLastHit();
        armed = false;
    }

    private void forgetLastHit() {
        lastChance = false;
        lastReset = false;
        lastResetTicks = NEVER;
    }

    private void distances(HitReach r) {
        if (!Double.isNaN(r.server())) {
            distanceHits++;
            distanceSum += r.server();
        }
        if (Double.isNaN(r.seen())) return;
        rewoundHits++;
        rewoundSum += r.seen();
        boolean inReach = r.seen() <= r.attackerReach() + REACH_MARGIN;
        if (!inReach) beyondReach++;
        if (Double.isNaN(r.back())) return;
        asymmetryHits++;
        asymmetrySum += r.back() - r.seen();
        if (inReach && r.back() > r.victimReach() + REACH_MARGIN) outranging++;
    }

    // ---- Ends ----

    /** Drops everything that is running, without counting it. */
    void clear() {
        previousRtt = Double.NaN;
        armed = false;
        hitTick = NEVER;
        startTick = NEVER;
        forgetLastHit();
    }

    /** The fight went on to this moment. */
    void commit() {
        attacks += pendingAttacks;
        misses += pendingMisses;
        pendingAttacks = pendingMisses = 0;
    }

    void absorb(Precision o) {
        // A player is in one fight at a time, so the samples of one side are the later ones
        boolean later = o.rttTick > rttTick;
        double[] own = keptRtts();
        double[] others = o.keptRtts();
        rttKept = rttNext = 0;
        for (double ms : later ? own : others) keep(ms);
        for (double ms : later ? others : own) keep(ms);
        rttSamples += o.rttSamples;
        jitterSum += o.jitterSum;
        jitters += o.jitters;
        if (later) {
            previousRtt = o.previousRtt;
            rttTick = o.rttTick;
        }
        attacks += o.attacks;
        pendingAttacks += o.pendingAttacks;
        misses += o.misses;
        pendingMisses += o.pendingMisses;
        chances += o.chances;
        resets += o.resets;
        timedResets += o.timedResets;
        resetTicks += o.resetTicks;
        if (o.hitTick > hitTick) {
            armed = o.armed;
            hitTick = o.hitTick;
            startTick = o.startTick;
            lastChance = o.lastChance;
            lastReset = o.lastReset;
            lastResetTicks = o.lastResetTicks;
        }
        distanceHits += o.distanceHits;
        distanceSum += o.distanceSum;
        rewoundHits += o.rewoundHits;
        rewoundSum += o.rewoundSum;
        beyondReach += o.beyondReach;
        asymmetryHits += o.asymmetryHits;
        asymmetrySum += o.asymmetrySum;
        outranging += o.outranging;
    }

    void writeTo(FightRecord.Participant r) {
        r.rttSamples = rttSamples;
        if (rttKept > 0) {
            double[] sorted = Arrays.copyOf(rtts, rttKept);
            Arrays.sort(sorted);
            r.rttMedianMs = step(LatencyProbe.median(sorted), RTT_STEP);
            r.rttP95Ms = step(sorted[(int) Math.ceil(sorted.length * 0.95) - 1], RTT_STEP);
        }
        if (jitters > 0) r.rttJitterMs = step(jitterSum / jitters, JITTER_STEP);
        r.swingAttacks = attacks;
        r.swingMisses = misses;
        if (attacks + misses > 0) r.swingAccuracy = Telemetry.round((double) attacks / (attacks + misses), 3);
        r.sprintResetChances = chances;
        r.sprintResetHits = resets;
        if (timedResets > 0) r.sprintResetAvgMs = (int) Math.round((double) resetTicks * TICK_MS / timedResets);
        r.distanceHits = distanceHits;
        if (distanceHits > 0) r.hitDistanceAvg = Telemetry.round(distanceSum / distanceHits, 2);
        r.rewoundHits = rewoundHits;
        if (rewoundHits > 0) r.hitDistanceRewoundAvg = Telemetry.round(rewoundSum / rewoundHits, 2);
        r.rewoundHitsBeyondReach = beyondReach;
        r.asymmetryHits = asymmetryHits;
        if (asymmetryHits > 0) r.distanceAsymmetryAvg = Telemetry.round(asymmetrySum / asymmetryHits, 2);
        r.outrangingHits = outranging;
    }

    private static int step(double ms, int step) {
        return (int) Math.round(ms / step) * step;
    }
}
