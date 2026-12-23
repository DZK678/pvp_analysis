package dev.pvpanalysis.core.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PositionHistoryTest {
    private static final double EPS = 1e-9;
    private final PositionHistory history = new PositionHistory();

    private void at(long tick, double x) {
        history.record(tick, x, 0, 0, 0.6, 1.8);
    }

    /** From an eye at x = 0, level with the body: the distance is the centre minus half the width. */
    private double centre(double ticksBack) {
        return history.distance(0, 1, 0, ticksBack) + 0.3;
    }

    @Test
    void theNewestSampleAndInterpolation() {
        for (int i = 0; i < 4; i++) at(i, 10 + i);
        assertEquals(13, centre(0), EPS);
        assertEquals(12, centre(1), EPS);
        assertEquals(11.75, centre(1.25), EPS);
        assertEquals(10, centre(3), EPS, "the oldest");
    }

    @Test
    void neverOlderThanTheHistory() {
        assertTrue(Double.isNaN(centre(0)), "empty");
        at(0, 10);
        at(1, 11);
        assertEquals(10, centre(1), EPS);
        assertTrue(Double.isNaN(centre(1.01)));
        assertTrue(Double.isNaN(centre(-0.1)));
        assertTrue(Double.isNaN(centre(Double.NaN)));
    }

    @Test
    void theRingWrapsAround() {
        for (int i = 0; i < 100; i++) at(i, 10 + i);
        assertEquals(109, centre(0), EPS);
        assertEquals(78.5, centre(30.5), EPS);
        assertEquals(78, centre(31), EPS);
        assertTrue(Double.isNaN(centre(31.5)));
    }

    @Test
    void aGapOrAClearStartsAgain() {
        at(0, 10);
        at(1, 11);
        at(3, 13);
        assertEquals(13, centre(0), EPS);
        assertTrue(Double.isNaN(centre(1)));
        history.clear();
        assertTrue(Double.isNaN(centre(0)));
        at(4, 14);
        assertEquals(14, centre(0), EPS);
    }

    @Test
    void aTeleportStartsAgain() {
        at(0, 10);
        at(1, 20);
        assertEquals(10, centre(1), EPS, "exactly the largest step");
        at(2, 30.5);
        assertEquals(30.5, centre(0), EPS);
        assertTrue(Double.isNaN(centre(1)));
    }

    @Test
    void theHitboxOfTheNearerSample() {
        history.record(0, 10, 0, 0, 0.6, 1.8);
        history.record(1, 10, 0, 0, 0.6, 1.5);
        assertEquals(1.5, history.distance(10, 3, 0, 0.4), EPS);
        assertEquals(1.2, history.distance(10, 3, 0, 0.6), EPS);
    }

    @Test
    void distanceToTheHitbox() {
        history.record(0, 10, 64, 10, 0.6, 1.8);
        assertEquals(0, history.distance(10.2, 65, 9.9, 0), EPS, "inside");
        assertEquals(5, history.distance(10.3 + 3, 65, 10.3 + 4, 0), EPS);
        assertEquals(2, history.distance(10, 62, 10, 0), EPS, "from below");
    }

    @Test
    void howFarBackTheViewIs() {
        assertEquals(3, PositionHistory.viewTicksBack(0));
        assertEquals(5, PositionHistory.viewTicksBack(100));
        assertEquals(23, PositionHistory.viewTicksBack(1000));
        assertTrue(Double.isNaN(PositionHistory.viewTicksBack(1000.1)));
        assertTrue(Double.isNaN(PositionHistory.viewTicksBack(Double.NaN)));
    }

    /**
     * A vanilla 1.21.1 client looking at a player who sprints past: the server sends every second tick, the client
     * moves the player to the last position it knows in 3 steps, and picks its target before that step.
     *
     * @return the mean error of the rewound position in blocks
     */
    private static double error(double rttMs, double viewDelay) {
        double speed = 0.28;
        double way = rttMs / 2 / 50;
        double sum = 0;
        int hits = 0;
        for (double phase = 0; phase < 2; phase += 0.1) { // the server sends in every other tick
            double shown = 0;
            double target = 0;
            int steps = 0;
            int received = 0;
            for (int c = 0; c < 120; c++) {
                double now = c + phase;
                while (received + 2 + way <= now) {
                    received += 2;
                    target = received * speed;
                    steps = 3;
                }
                double arrives = now + way;
                if (c > 60) {
                    PositionHistory history = new PositionHistory();
                    int newest = (int) Math.floor(arrives);
                    for (int t = newest - 31; t <= newest; t++) history.record(t, t * speed, 0, 0, 0.6, 1.8);
                    double rewound = history.distance(-100, 1, 0, rttMs / 50 + viewDelay) - 100 + 0.3;
                    sum += Math.abs(rewound - shown);
                    hits++;
                }
                if (steps > 0) shown += (target - shown) / steps--;
            }
        }
        return sum / hits;
    }

    @Test
    void theDelayFitsAVanillaClient() {
        for (double rtt : new double[]{20, 100, 150, 250}) {
            double error = error(rtt, PositionHistory.VIEW_DELAY_TICKS);
            assertTrue(error < 0.2, rtt + " ms: " + error);
            assertTrue(error < error(rtt, 1) && error < error(rtt, 5), rtt + " ms");
        }
    }
}
