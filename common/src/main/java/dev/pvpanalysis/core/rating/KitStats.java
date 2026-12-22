package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;

import java.util.List;

/**
 * Statistics of one kit, worked out from the samples of a profile whenever they are shown; nothing here is stored.
 *
 * <p>Limits: a profile keeps its last 400 rated fights, so the totals of the kits can be lower than the overall ones.
 * A combat log without a Skill sample, a fight no kit fits and an old one missing from the history count only
 * overall. There is no Elo per kit.
 */
public final class KitStats {
    /** How much the fights behind a kit's tier say. */
    public enum Confidence {
        LOW("low"), MEDIUM("medium"), HIGH("high");

        /** Stable key for JSON and translations. */
        public final String key;

        Confidence(String key) {
            this.key = key;
        }
    }

    private KitStats() {
    }

    /**
     * A detached profile with only the fights of this kit, so tier, review and dossier work on it unchanged. It shares
     * the samples with the original and must never reach the {@code StorageManager}: its totals are not the player's.
     */
    public static PlayerProfile project(PlayerProfile profile, CombatKit kit, PvpConfig c) {
        PlayerProfile p = new PlayerProfile(profile.uuid, profile.name, profile.elo);
        p.peakElo = profile.peakElo;
        for (FightSample s : profile.samples) {
            if (s.kit != kit) continue;
            p.samples.add(s);
            // The same rule as the overall counters: a repeat opponent changes Skill, but not the record
            if (s.repeat) continue;
            p.validFights++;
            if (s.outcome != null) {
                switch (s.outcome) {
                    case WIN -> p.wins++;
                    case LOSS -> p.losses++;
                    case DRAW -> p.draws++;
                }
            }
            if (s.techniques != null) s.techniques.forEach((k, v) -> p.techniqueTotals.merge(k, v, Integer::sum));
        }
        FightProcessor.recompute(p, c);
        return p;
    }

    /**
     * From the weight of the kit's fights, not their number: quickdrops and repeat opponents add little. The steps are
     * one and three times the fights a tier needs.
     */
    public static Confidence confidence(List<FightSample> samples, PvpConfig c) {
        int base = Math.max(1, c.minFightsForTier);
        double weight = samples.stream().mapToDouble(s -> s.weight).sum() + 1e-9;
        return weight < base ? Confidence.LOW : weight < 3.0 * base ? Confidence.MEDIUM : Confidence.HIGH;
    }
}
