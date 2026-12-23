package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.combat.LatencyProbe;
import dev.pvpanalysis.core.combat.SwingFilter;

/** Implemented by {@code ServerGamePacketListenerImpl}: what is measured about one connection and dies with it. */
public interface CombatConnection {
    /** Thread-safe: the pongs arrive on the network thread. */
    LatencyProbe pvpAnalysis$latency();

    /** Server thread only. */
    SwingFilter pvpAnalysis$swings();
}
