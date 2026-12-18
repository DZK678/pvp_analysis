package dev.pvpanalysis.mc;

import java.util.Map;
import java.util.WeakHashMap;

/** A per-player rate limit. Server thread only. Keys are held weakly, so players who left are not kept in memory. */
public final class Cooldown<K> {
    private final long millis;
    private final Map<K, Long> last = new WeakHashMap<>();

    public Cooldown(long millis) {
        this.millis = millis;
    }

    /** @return true when the action is allowed now; a refused attempt does not restart the cooldown */
    public boolean tryUse(K key, long now) {
        Long previous = last.get(key);
        if (previous != null && now - previous < millis) return false;
        last.put(key, now);
        return true;
    }
}
