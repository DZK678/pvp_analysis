package dev.pvpanalysis.core.combat;

/**
 * Where one player was at the end of the last ticks, to find out where others saw them. It is a measurement only and
 * never leaves memory. Reading and writing allocate nothing.
 */
public final class PositionHistory {
    /**
     * How much later than the round trip a vanilla client shows other players, in ticks. Their positions are sent
     * every 2 ticks and smoothed over 3, and the target is picked before that tick's step: 3 ticks, plus half a tick
     * on average until the client's next tick. An attack arrives on average half a tick after the newest sample here,
     * which takes that half tick back. The error is about 1 tick, and more right after knockback, when vanilla sends
     * extra updates.
     */
    public static final double VIEW_DELAY_TICKS = 3;
    /** Above this the connection stutters, and a median says nothing about a single hit. */
    private static final double MAX_RTT_MS = 1000;
    private static final int TICK_MS = 50;
    /** Moving further than this in one tick is a teleport. */
    public static final double MAX_STEP = 10;
    private static final int TICKS = 32;

    private final double[] x = new double[TICKS];
    private final double[] y = new double[TICKS];
    private final double[] z = new double[TICKS];
    private final double[] width = new double[TICKS];
    private final double[] height = new double[TICKS];
    private int newest;
    private int size;
    private long lastTick;

    /** At the end of a tick; a missed tick or a teleport starts the history again. */
    public void record(long tick, double x, double y, double z, double width, double height) {
        if (size > 0) {
            double dx = x - this.x[newest];
            double dy = y - this.y[newest];
            double dz = z - this.z[newest];
            if (tick != lastTick + 1 || dx * dx + dy * dy + dz * dz > MAX_STEP * MAX_STEP) clear();
        }
        lastTick = tick;
        newest = (newest + 1) % TICKS;
        size = Math.min(size + 1, TICKS);
        this.x[newest] = x;
        this.y[newest] = y;
        this.z[newest] = z;
        this.width[newest] = width;
        this.height[newest] = height;
    }

    public void clear() {
        size = 0;
    }

    /** How old the picture is that an attack arriving now was aimed at; NaN when the round trip time is of no use. */
    public static double viewTicksBack(double rttMs) {
        return rttMs <= MAX_RTT_MS ? rttMs / TICK_MS + VIEW_DELAY_TICKS : Double.NaN;
    }

    /**
     * From an eye to the hitbox this player had some ticks before the newest sample, in blocks.
     *
     * @return NaN when the history does not reach that far
     */
    public double distance(double eyeX, double eyeY, double eyeZ, double ticksBack) {
        if (!(ticksBack >= 0) || ticksBack > size - 1) return Double.NaN;
        int whole = (int) ticksBack;
        double part = ticksBack - whole;
        int later = index(whole);
        int earlier = part > 0 ? index(whole + 1) : later;
        int nearer = part <= 0.5 ? later : earlier;
        double half = width[nearer] / 2;
        double bottom = lerp(y[later], y[earlier], part);
        double dx = Math.max(Math.abs(eyeX - lerp(x[later], x[earlier], part)) - half, 0);
        double dy = Math.max(Math.max(bottom - eyeY, eyeY - bottom - height[nearer]), 0);
        double dz = Math.max(Math.abs(eyeZ - lerp(z[later], z[earlier], part)) - half, 0);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private int index(int ticksBack) {
        return Math.floorMod(newest - ticksBack, TICKS);
    }

    private static double lerp(double from, double to, double part) {
        return from + (to - from) * part;
    }
}
