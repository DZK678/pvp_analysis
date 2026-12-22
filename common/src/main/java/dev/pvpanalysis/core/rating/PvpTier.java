package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.PlayerProfile;

import java.util.Arrays;

/**
 * PvP tiers from LT6 (lowest) to HT1, mapped from Skill Score by {@link PvpConfig#tierThresholds}. Every number has a
 * low, middle and high tier (LT, MT, HT). The constants are in ascending order, which {@link #next} and every
 * comparison of ordinals rely on. This is the only list of tiers and their colours.
 */
public enum PvpTier {
    UNRANKED(0x77798A),
    // One hue per number, brighter from LT to HT
    LT6(0x8E93A6), MT6(0xA6ABBD), HT6(0xBEC3D4), // silver
    LT5(0x3FA79A), MT5(0x55C2B4), HT5(0x74DCCF), // teal
    LT4(0x5B8DEF), MT4(0x7AA5F5), HT4(0x9CBEFA), // blue
    LT3(0xA078E8), MT3(0xB794F2), HT3(0xCFB3FA), // violet
    LT2(0xE0803A), MT2(0xF09A55), HT2(0xFAB67C), // orange
    LT1(0xE0AE2E), MT1(0xF5C842), HT1(0xFFE070); // gold

    private static final PvpTier[] RANKED = Arrays.copyOfRange(values(), 1, values().length);

    private final int color;

    PvpTier(int color) {
        this.color = color;
    }

    /** LT6..HT1 in ascending order. */
    public static PvpTier[] ranked() {
        return RANKED.clone();
    }

    /** The tier of this name, or null: a name from a server with another mod version may be unknown. */
    public static PvpTier byName(String name) {
        for (PvpTier t : values()) {
            if (t.name().equals(name)) return t;
        }
        return null;
    }

    /** The colour of the tier as 0xRRGGBB. */
    public int color() {
        return color;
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
