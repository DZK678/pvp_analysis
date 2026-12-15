package dev.pvpanalysis.core.combat;

import java.util.Map;
import java.util.UUID;

/**
 * @param killer       last attacker, credited with the kill (also for lava, falls, crystals...)
 * @param damageShares each attacker's share of the damage dealt to the victim, summing to 1
 */
public record Defeat(UUID victim, UUID killer, boolean combatLog, Map<UUID, Double> damageShares) {
}
