package dev.pvpanalysis.core.combat;

/**
 * Finds the main hand swings of one connection that hit nothing at all. A client swings after almost everything it
 * does, and sends the reason first, in the same ordered stream; a swing without one was a click into the air. In
 * doubt a swing is explained: a lost miss does less harm than an invented one.
 */
public final class SwingFilter {
    /** The reason and its swing leave the client together, but may be handled in different ticks. */
    private static final int REASON_TICKS = 2;
    /** The client swings on for 5 ticks after it has finished a block. */
    private static final int DIG_GRACE_TICKS = 6;
    /** The longest round trip an echo is waited for. */
    private static final int ECHO_TICKS = 20;
    private static final long NEVER = Long.MIN_VALUE / 2;

    private long reasonTick = NEVER;
    /** The last of an unbroken row of swings that began with digging. */
    private long digTick = NEVER;
    private long dugTick = NEVER;
    private long echoTick = NEVER;
    private long airTick = NEVER;
    private long missTick = NEVER;

    /** An attack, a use of an item, block or entity, or a dropped item: the client swings right after it. */
    public void reason(long tick) {
        reasonTick = tick;
    }

    /**
     * From here on the client swings every tick without another packet. The server normally knows, but not when it
     * has refused the block (spawn protection, a claim), so the unbroken row of swings is followed here as well.
     */
    public void digStarted(long tick) {
        reason(tick);
        digTick = tick;
    }

    public void digFinished(long tick) {
        reason(tick);
        digTick = NEVER;
        dugTick = tick;
    }

    /** The client let go; it does not swing for that. */
    public void digAborted() {
        digTick = NEVER;
    }

    /**
     * The server shows the player a swing of their own (after some uses, such as a bed that explodes). The client
     * plays it like any other swing, and so reports it back one round trip later.
     */
    public void echoExpected(long tick) {
        echoTick = tick;
    }

    /**
     * A main hand swing has arrived; at most one per tick is into the air.
     *
     * @param digging the server knows that the player is digging
     */
    public boolean isAirSwing(long tick, boolean digging) {
        missTick = NEVER;
        boolean explained = tick - reasonTick <= REASON_TICKS;
        reasonTick = NEVER;
        if (tick - digTick <= REASON_TICKS) {
            digTick = tick;
            explained = true;
        }
        if (explained || digging || tick - dugTick <= DIG_GRACE_TICKS || tick == airTick) return false;
        if (tick - echoTick <= ECHO_TICKS) {
            echoTick = NEVER;
            return false;
        }
        airTick = tick;
        return true;
    }

    /** The last air swing has been counted as a miss. */
    public void missed(long tick) {
        missTick = tick;
    }

    /**
     * A click in an open inventory. Throwing an item out of one is the only swing whose packet comes before its
     * reason, and with a screen open nobody can attack.
     *
     * @return true when the miss just counted was such a throw and has to be taken back
     */
    public boolean menuClicked(long tick) {
        boolean thrown = tick - missTick <= REASON_TICKS;
        missTick = NEVER;
        return thrown;
    }
}
