package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.config.PvpConfig;

/** Asymmetric Elo: wins move the rating more than losses, and a loss is capped. */
public final class SoftEloCalculator {
    private SoftEloCalculator() {
    }

    public static double expected(double own, double opponent) {
        return 1.0 / (1.0 + Math.pow(10, (opponent - own) / 400.0));
    }

    /** Positive change for a (shared) win. */
    public static double gain(double winnerElo, double loserElo, double damageShare, double gearFactor, PvpConfig c) {
        return c.eloKWin * (1 - expected(winnerElo, loserElo)) * damageShare * gearFactor;
    }

    /** Positive number to subtract for losing to one attacker; cap the sum with {@link #capLoss}. */
    public static double loss(double loserElo, double winnerElo, double damageShare, double gearFactor, PvpConfig c) {
        return c.eloKLoss * expected(loserElo, winnerElo) * damageShare * gearFactor;
    }

    public static double capLoss(double loss, PvpConfig c) {
        return Math.min(loss, c.maxEloLoss);
    }

    /** 1 unless the penalty is enabled and the winner was better equipped; then down to 1 - gearPenaltyMax. */
    public static double gearFactor(double winnerGear, double loserGear, PvpConfig c) {
        if (!c.gearPenaltyEnabled || winnerGear <= loserGear || winnerGear <= 0) return 1;
        return Math.max(1 - c.gearPenaltyMax, loserGear / winnerGear);
    }

    /** Decays an inactive player's rating toward (never below) the starting value. */
    public static double decay(double elo, double days, PvpConfig c) {
        if (!c.eloDecayEnabled || days <= 0 || elo <= c.eloStart) return elo;
        return Math.max(c.eloStart, elo - days * c.eloDecayPerDay);
    }
}
