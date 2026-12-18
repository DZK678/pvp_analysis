package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.PlayerProfile;

import java.util.Arrays;

/** PvP tiers from LT6 (lowest) to HT1, mapped from Skill Score by {@link PvpConfig#tierThresholds}. */
public enum PvpTier {
    UNRANKED, LT6, HT6, LT5, HT5, LT4, HT4, LT3, HT3, LT2, HT2, LT1, HT1;

    private static final PvpTier[] RANKED = Arrays.copyOfRange(values(), 1, values().length);

    /** LT6..HT1 in ascending order. */
    public static PvpTier[] ranked() {
        return RANKED.clone();
    }

    /** Lowest Skill Score of this tier; 0 for UNRANKED. */
    public double threshold(PvpConfig c) {
        return this == UNRANKED ? 0 : c.tierThresholds.get(name());
    }

    /** The next tier up; null for HT1 and UNRANKED. */
    public PvpTier next() {
        return this == UNRANKED || this == HT1 ? null : values()[ordinal() + 1];
    }

    /** Highest tier whose threshold the score reaches; LT6 below every threshold. */
    public static PvpTier forSkill(double skill, PvpConfig c) {
        PvpTier result = LT6;
        for (PvpTier t : RANKED) {
            if (skill >= t.threshold(c)) result = t;
        }
        return result;
    }

    /** The player's tier, or UNRANKED with fewer than {@code minFightsForTier} valid fights. */
    public static PvpTier of(PlayerProfile p, PvpConfig c) {
        return p.validFights < c.minFightsForTier ? UNRANKED : forSkill(p.skill, c);
    }
}
