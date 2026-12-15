package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.config.PvpConfig;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Decides which participants had a real fight. Works per participant, so in a group fight a bystander who was
 * scratched once is not rated together with the people who actually fought.
 */
public final class FightValidator {
    private FightValidator() {
    }

    /**
     * @param valid       participants who passed the normal rules (Skill and Elo)
     * @param eloEligible {@code valid} plus both sides of a combat log, which is always a defeat
     */
    public record Result(Set<UUID> valid, Set<UUID> eloEligible) {
    }

    public static Result validate(CombatSession session, PvpConfig c) {
        Set<UUID> valid = new HashSet<>();
        boolean longEnough = session.durationSeconds() >= c.minFightSeconds;

        for (ParticipantState a : session.participants()) {
            for (UUID victimId : a.damageTo.keySet()) {
                ParticipantState v = session.participant(victimId);
                if (v == null || !v.notAfk) continue;
                boolean decisive = isDecisive(session, a, v, c);
                boolean burst = decisive && a.burstTo.containsKey(victimId);
                if (decisive && (longEnough || burst)) {
                    valid.add(a.uuid);
                    valid.add(v.uuid);
                }
            }
            if (longEnough && a.notAfk && a.dealt >= c.minMutualDamage && a.taken >= c.minMutualDamage) {
                valid.add(a.uuid);
            }
        }
        // A 1vX target beaten by several weak attackers has no single decisive pair
        for (ParticipantState v : session.participants()) {
            if (longEnough && v.notAfk && v.taken >= c.minOneSidedDamage) valid.add(v.uuid);
        }

        Set<UUID> elo = new HashSet<>(valid);
        for (Defeat d : session.defeats()) {
            if (d.combatLog() && session.participant(d.victim()).notAfk) {
                elo.add(d.victim());
                elo.addAll(d.damageShares().keySet());
            }
        }
        return new Result(valid, elo);
    }

    private static boolean isDecisive(CombatSession s, ParticipantState a, ParticipantState v, PvpConfig c) {
        return a.damageTo.getOrDefault(v.uuid, 0.0) >= c.minOneSidedDamage
                || a.poppedTotemOf.contains(v.uuid)
                || s.defeats().stream().anyMatch(d -> !d.combatLog() && d.victim().equals(v.uuid)
                && d.damageShares().containsKey(a.uuid));
    }
}
