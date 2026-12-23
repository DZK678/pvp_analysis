package dev.pvpanalysis.core.combat;

import java.util.Arrays;

/**
 * Round trip times of one connection, from pings the server sends and the pongs a vanilla client answers with. The
 * only object of the mod that two threads share: the server thread sends and drains, the network thread answers.
 */
public final class LatencyProbe {
    /** Anticheats number their own pings within 16 bits; these ids can never be mistaken for one. */
    private static final int ID_PREFIX = 0x5A500000;
    private static final int SEQUENCE_MASK = 0xFFFF;
    private static final int PENDING = 16;
    private static final int RECENT = 5;

    private final int[] ids = new int[PENDING];
    private final long[] sentAt = new long[PENDING];
    private final boolean[] pending = new boolean[PENDING];
    /** Never starts again during the life of a connection, or a late answer could match a new probe. */
    private int sequence;

    /** Answers not drained yet; there cannot be more than there were probes to answer. */
    private double[] samples = new double[PENDING];
    private int sampleCount;
    private final double[] recent = new double[RECENT];
    private int recentCount;

    /** A probe is about to be sent. @return its id */
    public synchronized int sent(long nanos) {
        int id = ID_PREFIX | sequence;
        int slot = sequence % PENDING;
        sequence = (sequence + 1) & SEQUENCE_MASK;
        ids[slot] = id;
        sentAt[slot] = nanos;
        pending[slot] = true;
        return id;
    }

    /** Any pong of the connection, on the network thread; most of them may belong to someone else. */
    public synchronized void answered(int id, long nanos) {
        int slot = (id & SEQUENCE_MASK) % PENDING;
        if (!pending[slot] || ids[slot] != id) return;
        pending[slot] = false;
        double ms = (nanos - sentAt[slot]) / 1e6;
        if (sampleCount == samples.length) samples = Arrays.copyOf(samples, sampleCount * 2);
        samples[sampleCount++] = ms;
        recent[recentCount++ % RECENT] = ms;
    }

    /** The round trip times in ms measured since the last call. */
    public synchronized double[] drain() {
        double[] drained = Arrays.copyOf(samples, sampleCount);
        sampleCount = 0;
        return drained;
    }

    /** The latency right now: the median of the last few answers, or NaN without one. */
    public synchronized double rttMs() {
        double[] sorted = Arrays.copyOf(recent, Math.min(recentCount, RECENT));
        Arrays.sort(sorted);
        return median(sorted);
    }

    /** A new fight: an answer to an older probe must not count for it. */
    public synchronized void reset() {
        Arrays.fill(pending, false);
        sampleCount = 0;
        recentCount = 0;
    }

    /** NaN when empty. */
    static double median(double[] sorted) {
        int middle = sorted.length / 2;
        if (sorted.length == 0) return Double.NaN;
        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }
}
