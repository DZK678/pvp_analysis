package dev.pvpanalysis.mc;

import net.minecraft.network.DisconnectionDetails;

/** Implemented by {@code Connection}: the first recorded reason for closing it. Thread-safe. */
public interface DisconnectCause {
    void pvpAnalysis$setCause(DisconnectionDetails details);

    /** Null while nobody has asked to close the connection. */
    DisconnectionDetails pvpAnalysis$getCause();
}
