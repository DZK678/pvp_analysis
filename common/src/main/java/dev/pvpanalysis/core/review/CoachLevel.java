package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.rating.PvpTier;

/** How much a player already knows: it decides which text of a tip they read. */
public enum CoachLevel {
    BEGINNER("beginner"), INTERMEDIATE("intermediate"), ADVANCED("advanced");

    /** Part of the translation key of a tip. */
    public final String key;

    CoachLevel(String key) {
        this.key = key;
    }

    /** Beginner up to HT5, intermediate from LT4, advanced from LT2. */
    public static CoachLevel of(PvpTier tier) {
        if (tier.ordinal() >= PvpTier.LT2.ordinal()) return ADVANCED;
        return tier.ordinal() >= PvpTier.LT4.ordinal() ? INTERMEDIATE : BEGINNER;
    }
}
