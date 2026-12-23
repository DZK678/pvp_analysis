package dev.pvpanalysis.core.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwingFilterTest {
    private final SwingFilter filter = new SwingFilter();

    private boolean air(long tick) {
        return filter.isAirSwing(tick, false);
    }

    @Test
    void aSwingWithoutAReasonIsIntoTheAir() {
        assertTrue(air(0));
        assertTrue(air(1));
    }

    @Test
    void anAttackUseOrDropExplainsOneSwing() {
        filter.reason(10);
        filter.reason(10); // interactAt and interact of one click
        assertFalse(air(10));
        assertTrue(air(10), "used up");
    }

    @Test
    void theReasonMayArriveATickOrTwoEarlier() {
        filter.reason(10);
        assertFalse(air(11));
        filter.reason(20);
        assertFalse(air(22));
    }

    @Test
    void aReasonWithoutASwingIsForgotten() {
        filter.reason(10);
        assertTrue(air(13));
        filter.reason(20);
        assertTrue(air(23));
        assertTrue(air(24), "and stays forgotten");
    }

    @Test
    void diggingSwingsEveryTick() {
        filter.digStarted(10);
        assertFalse(filter.isAirSwing(10, true));
        for (int tick = 10; tick < 40; tick++) assertFalse(filter.isAirSwing(tick, true));
        filter.digAborted();
        assertTrue(air(40));

        // The connection stuttered: the row is broken, but the server knows better
        filter.digStarted(50);
        assertFalse(filter.isAirSwing(50, true));
        assertFalse(filter.isAirSwing(60, true));
    }

    @Test
    void swingsGoOnAfterAFinishedBlock() {
        filter.digStarted(10);
        filter.digFinished(30);
        for (int tick = 30; tick <= 36; tick++) assertFalse(air(tick), "tick " + tick);
        assertTrue(air(37));
    }

    /** Spawn protection or a claim: the server never starts to dig, but the client swings on until it lets go. */
    @Test
    void diggingTheServerRefuses() {
        filter.digStarted(10);
        for (int tick = 10; tick < 40; tick++) assertFalse(air(tick), "tick " + tick);
        filter.digAborted();
        assertTrue(air(40));

        // A block broken by one click is never aborted: the unbroken row of swings has to end it
        filter.digStarted(50);
        assertFalse(air(50));
        assertTrue(air(53));
        assertTrue(air(54));
    }

    @Test
    void oneAirSwingPerTick() {
        assertTrue(air(10));
        assertFalse(air(10));
        assertTrue(air(11));
    }

    /** The client answers a swing the server shows to the player himself with a swing packet of its own. */
    @Test
    void theEchoOfAServerSwing() {
        filter.reason(10);
        filter.echoExpected(10);
        assertFalse(air(10), "the click");
        assertFalse(air(14), "the echo");
        assertTrue(air(15));

        filter.echoExpected(30);
        assertTrue(air(51), "it never came");
    }

    /** Throwing an item out of an open inventory swings first and reports the click afterwards. */
    @Test
    void aClickInAnInventoryTakesTheMissBack() {
        assertTrue(air(10));
        filter.missed(10);
        assertTrue(filter.menuClicked(10));
        assertFalse(filter.menuClicked(10), "once");

        assertTrue(air(20));
        filter.missed(20);
        assertFalse(filter.menuClicked(23), "too late to belong together");

        assertTrue(air(30));
        filter.missed(30);
        filter.reason(31);
        assertFalse(air(31));
        assertFalse(filter.menuClicked(31), "the last swing was no miss");

        assertTrue(air(40));
        assertFalse(filter.menuClicked(40), "it had not been counted");
    }
}
