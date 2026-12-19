package dev.pvpanalysis.core.model;

import java.util.UUID;

/**
 * A cobweb placed next to an opponent during a fight. Whether anyone is in it is polled every tick, so it remembers
 * that it has already caught someone.
 */
public final class CobwebTrap {
    public final UUID owner;
    private boolean sprung;

    public CobwebTrap(UUID owner) {
        this.owner = owner;
    }

    /** @return true the first time only: one web is one trap, however long or often the victim is in it */
    public boolean spring() {
        boolean first = !sprung;
        sprung = true;
        return first;
    }
}
