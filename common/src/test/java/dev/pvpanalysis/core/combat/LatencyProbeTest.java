package dev.pvpanalysis.core.combat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LatencyProbeTest {
    private static final long MS = 1_000_000;
    private static final double[] NOTHING = {};

    private final LatencyProbe probe = new LatencyProbe();

    /** Sends a probe and answers it after this many milliseconds. */
    private void sample(double ms) {
        probe.answered(probe.sent(0), (long) (ms * MS));
    }

    @Test
    void onlyAnExactPendingIdIsAnAnswer() {
        int id = probe.sent(5 * MS);
        probe.answered(id + 1, 50 * MS);
        probe.answered(id & 0xFFFF, 50 * MS);
        probe.answered(0, 50 * MS);
        assertArrayEquals(NOTHING, probe.drain());
        assertTrue(Double.isNaN(probe.rttMs()));
        probe.answered(id, 47 * MS);
        probe.answered(id, 90 * MS); // once
        assertArrayEquals(new double[]{42}, probe.drain());
        assertArrayEquals(NOTHING, probe.drain(), "drained once");
        assertEquals(42, probe.rttMs(), "draining does not forget the latency");
    }

    @Test
    void onlyTheLastSixteenProbesArePending() {
        int first = probe.sent(0);
        int second = probe.sent(0);
        for (int i = 0; i < 15; i++) probe.sent(0);
        probe.answered(first, 10 * MS);
        assertArrayEquals(NOTHING, probe.drain());
        probe.answered(second, 20 * MS);
        assertArrayEquals(new double[]{20}, probe.drain());
    }

    @Test
    void answersOutOfOrder() {
        int a = probe.sent(0);
        int b = probe.sent(10 * MS);
        probe.answered(b, 40 * MS);
        probe.answered(a, 50 * MS);
        assertArrayEquals(new double[]{30, 50}, probe.drain());
    }

    @Test
    void aResetForgetsTheProbesButNotTheSequence() {
        sample(80);
        int late = probe.sent(0);
        probe.reset();
        assertArrayEquals(NOTHING, probe.drain());
        assertTrue(Double.isNaN(probe.rttMs()));
        probe.answered(late, 100 * MS);
        assertArrayEquals(NOTHING, probe.drain(), "an answer from before the reset");

        int next = probe.sent(200 * MS);
        assertEquals(late + 1, next, "starting again would reuse an id that is still on its way");
        probe.answered(late, 203 * MS);
        assertArrayEquals(NOTHING, probe.drain(), "a late answer after the first new probe");
        probe.answered(next, 260 * MS);
        assertArrayEquals(new double[]{60}, probe.drain());
    }

    @Test
    void theSequenceWrapsAndIdsStayOutsideSixteenBits() {
        int first = probe.sent(0);
        int id = first;
        for (int i = 1; i <= 0x10000; i++) {
            int next = probe.sent(0);
            assertNotEquals(id, next);
            assertEquals(0x5A50, next >>> 16);
            id = next;
        }
        assertEquals(first, id, "wraps at 16 bits");
        probe.answered(id, 7 * MS);
        assertArrayEquals(new double[]{7}, probe.drain());
    }

    @Test
    void theLatencyIsTheMedianOfTheLastFive() {
        sample(100);
        assertEquals(100, probe.rttMs());
        sample(200);
        assertEquals(150, probe.rttMs());
        for (double ms : new double[]{30, 40, 900, 50, 45}) sample(ms);
        assertEquals(45, probe.rttMs());
    }

    @Test
    void answersFromTheNetworkThread() throws InterruptedException {
        int count = 20_000;
        BlockingQueue<Integer> wire = new ArrayBlockingQueue<>(8);
        Thread network = new Thread(() -> {
            try {
                for (int i = 0; i < count; i++) {
                    int id = wire.take();
                    probe.answered(id, 25 * MS);
                    probe.answered(id, 99 * MS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        network.start();
        List<Double> samples = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            wire.put(probe.sent(0));
            for (double ms : probe.drain()) samples.add(ms);
        }
        network.join(20_000);
        for (double ms : probe.drain()) samples.add(ms);
        assertEquals(count, samples.size(), "every probe was answered while still pending, and counted once");
        assertTrue(samples.stream().allMatch(ms -> ms == 25));
    }
}
