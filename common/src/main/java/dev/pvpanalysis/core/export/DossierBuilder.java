package dev.pvpanalysis.core.export;

import com.google.gson.JsonObject;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.cost.LossReport;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.CombatStyleProfile;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.KitClassifier;
import dev.pvpanalysis.core.rating.KitStats;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.storage.StorageManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Period summary of one player for the external AI bot. */
public final class DossierBuilder {
    /** Field names become snake_case JSON keys. */
    private static final class Dossier {
        UUID uuid;
        String name;
        /** Only in the dossier of one kit; everything but Elo then covers the fights with this kit. */
        CombatKit kit;
        String confidence;
        int periodDays;
        long generatedAt;
        double skill;
        double elo;
        double peakElo;
        int validFightsTotal;
        CombatStyleProfile overallStyle;
        /** Ready-made review over the Skill Score window (see PlayerReviewAnalyzer). */
        PvpTier tier;
        PvpTier nextTier;
        PvpTier targetTier;
        Double pointsToNextTier;
        Integer fightsToRank;
        List<PlayerReview.MetricResult> strengths;
        List<PlayerReview.MetricResult> weaknesses;
        List<String> recommendations;
        /** Only in the general dossier: every played kit by its key, over the stored samples and not the period. */
        Map<String, KitSummary> kits;

        int fights;
        int validFights;
        int wins;
        int losses;
        int draws;
        int combatLogs;
        double winRate;
        double eloChange;
        double avgDamageDealt;
        double avgDamageTaken;
        double avgCritRate;
        int bestCombo;
        double avgFightSeconds;
        /** Null when the period has nothing to measure. */
        Double avgAttackCharge;
        Double avgRetotemTicks;
        int retotems;
        int failedRetotems;
        int debuffsThrown;
        int debuffMisses;
        int selfDebuffs;
        Double debuffQuality;
        int shieldBlocks;
        int shieldParries;
        Double shieldParryRate;
        int jumpResets;
        Double jumpResetRate;
        int spearHits;
        double cartDamage;
        int armorWear;
        int armorWearDealt;
        int xpBottlesUsed;
        int punishedBreaks;
        int healsUsed;
        int wastedHeals;
        int enemyHeals;
        Double healEfficiency;
        Map<String, Integer> techniques = new TreeMap<>();
        Map<String, Double> periodStyle = new TreeMap<>();
        Map<String, Opponent> opponents = new TreeMap<>();
        LossReport lossReport;
        List<Point> timeline = new ArrayList<>();
    }

    private static final class Opponent {
        String name;
        int fights;
        int wins;
        int losses;
    }

    private record Point(long timestamp, UUID fightId, Outcome outcome, double skill, double elo) {
    }

    /** {@code fights} are the valid ones without repeat opponents, so they are the sum of the three outcomes. */
    private record KitSummary(int fights, int wins, int losses, int draws, double skill, PvpTier tier,
                              PvpTier provisionalTier, String confidence) {
        static KitSummary of(PlayerProfile p, PvpConfig c) {
            PvpTier tier = PvpTier.of(p, c);
            return new KitSummary(p.validFights, p.wins, p.losses, p.draws, round(p.skill), tier,
                    tier == PvpTier.UNRANKED ? PvpTier.forSkill(p.skill, c) : null,
                    KitStats.confidence(p.samples, c).key);
        }
    }

    /** What a dossier says about kits: either it is about one of them, or it sums up all of them. */
    public static final class Kits {
        private final CombatKit kit;
        private final String confidence;
        private final Map<String, KitSummary> summaries;

        private Kits(CombatKit kit, String confidence, Map<String, KitSummary> summaries) {
            this.kit = kit;
            this.confidence = confidence;
            this.summaries = summaries;
        }

        /** @param projection see {@link KitStats#project} */
        public static Kits only(CombatKit kit, PlayerProfile projection, PvpConfig c) {
            return new Kits(kit, KitStats.confidence(projection.samples, c).key, null);
        }

        public static Kits summary(PlayerProfile profile, PvpConfig c) {
            Map<String, KitSummary> summaries = new LinkedHashMap<>();
            for (CombatKit kit : CombatKit.values()) {
                PlayerProfile p = KitStats.project(profile, kit, c);
                if (!p.samples.isEmpty()) summaries.put(kit.key, KitSummary.of(p, c));
            }
            return new Kits(null, null, summaries);
        }
    }

    private DossierBuilder() {
    }

    /** @param fights the player's fights, newest first */
    public static JsonObject build(PlayerProfile profile, List<FightRecord> fights, int days, long now) {
        return build(profile, fights, days, now, null, null);
    }

    /**
     * @param review added as tier, next_tier, strengths, weaknesses...; null leaves those keys out
     * @param kits   for a single kit, the profile is its projection and other fights are skipped; null leaves the
     *               keys about kits out
     */
    public static JsonObject build(PlayerProfile profile, List<FightRecord> fights, int days, long now,
                                   PlayerReview review, Kits kits) {
        Dossier d = new Dossier();
        d.uuid = profile.uuid;
        d.name = profile.name;
        d.periodDays = days;
        d.generatedAt = now;
        d.skill = round(profile.skill);
        d.elo = round(profile.elo);
        d.peakElo = round(profile.peakElo);
        d.validFightsTotal = profile.validFights;
        d.overallStyle = profile.style;
        if (review != null) {
            d.tier = review.currentTier;
            d.nextTier = review.nextTier;
            d.targetTier = review.targetTier;
            d.pointsToNextTier = review.pointsToNextTier;
            d.fightsToRank = review.fightsToRank;
            d.strengths = review.strengths;
            d.weaknesses = review.weaknesses;
            d.recommendations = review.recommendations;
        }
        if (kits != null) {
            d.kit = kits.kit;
            d.confidence = kits.confidence;
            d.kits = kits.summaries;
        }
        if (d.kit != null) {
            fights = fights.stream().filter(f -> {
                FightRecord.Participant p = f.participant(profile.uuid);
                return p != null && KitClassifier.classify(p) == d.kit;
            }).toList();
        }
        long since = now - days * 86_400_000L;
        d.lossReport = LossReport.of(profile.uuid, fights, since);

        double chargeSum = 0;
        int chargeHits = 0;
        double retotemSum = 0;
        double debuffSum = 0;
        int meleeHitsTaken = 0;
        for (FightRecord f : fights) {
            FightRecord.Participant p = f.participant(profile.uuid);
            if (p == null || f.timestamp < since) continue;
            d.fights++;
            if (p.combatLogged) d.combatLogs++;
            if (!p.eloCounted && !p.skillCounted) continue;
            d.validFights++;
            switch (p.outcome) {
                case WIN -> d.wins++;
                case LOSS -> d.losses++;
                case DRAW -> d.draws++;
            }
            d.eloChange += p.eloAfter - p.eloBefore;
            d.avgDamageDealt += p.damageDealt;
            d.avgDamageTaken += p.damageTaken;
            d.avgCritRate += p.critRate;
            d.avgFightSeconds += f.durationSeconds;
            d.bestCombo = Math.max(d.bestCombo, p.maxCombo);
            if (p.avgAttackCharge != null) {
                chargeSum += p.avgAttackCharge * Math.max(1, p.meleeHits);
                chargeHits += Math.max(1, p.meleeHits);
            }
            if (p.avgRetotemTicks != null) retotemSum += p.avgRetotemTicks * p.retotems;
            d.retotems += p.retotems;
            d.failedRetotems += p.failedRetotems;
            if (p.debuffQuality != null) debuffSum += p.debuffQuality * p.debuffsThrown;
            d.debuffsThrown += p.debuffsThrown;
            d.debuffMisses += p.debuffMisses;
            d.selfDebuffs += p.selfDebuffs;
            d.shieldBlocks += p.shieldBlocks;
            d.shieldParries += p.shieldParries;
            d.jumpResets += p.jumpResets;
            meleeHitsTaken += p.meleeHitsTaken;
            d.spearHits += p.spearHits;
            d.cartDamage += p.cartDamage;
            d.armorWear += p.armorWear;
            d.armorWearDealt += p.armorWearDealt;
            d.xpBottlesUsed += p.xpBottlesUsed;
            d.punishedBreaks += p.punishedBreaks;
            d.healsUsed += p.healsUsed;
            d.wastedHeals += p.wastedHeals;
            d.enemyHeals += p.enemyHeals;
            p.techniques.forEach((k, v) -> d.techniques.merge(k, v, Integer::sum));
            p.fightStyle.forEach((k, v) -> d.periodStyle.merge(k, v, Double::sum));
            for (FightRecord.Participant o : f.participants) {
                if (!p.damageTo.containsKey(o.uuid) && !o.damageTo.containsKey(p.uuid)) continue;
                Opponent op = d.opponents.computeIfAbsent(o.uuid.toString(), k -> new Opponent());
                if (op.name == null) op.name = o.name;
                op.fights++;
                if (p.outcome == Outcome.WIN) op.wins++;
                if (p.outcome == Outcome.LOSS) op.losses++;
            }
            d.timeline.add(new Point(f.timestamp, f.fightId, p.outcome, p.skillAfter, p.eloAfter));
        }
        if (d.validFights > 0) {
            int n = d.validFights;
            d.winRate = round((double) d.wins / n);
            d.avgDamageDealt = round(d.avgDamageDealt / n);
            d.avgDamageTaken = round(d.avgDamageTaken / n);
            d.avgCritRate = round(d.avgCritRate / n);
            d.avgFightSeconds = round(d.avgFightSeconds / n);
            d.periodStyle.replaceAll((k, v) -> round(v / n));
        }
        d.eloChange = round(d.eloChange);
        d.cartDamage = round(d.cartDamage);
        if (chargeHits > 0) d.avgAttackCharge = round3(chargeSum / chargeHits);
        if (d.retotems > 0) d.avgRetotemTicks = round(retotemSum / d.retotems);
        if (d.debuffsThrown > 0) d.debuffQuality = round3(debuffSum / d.debuffsThrown);
        if (d.shieldBlocks > 0) d.shieldParryRate = round3((double) d.shieldParries / d.shieldBlocks);
        if (meleeHitsTaken > 0) d.jumpResetRate = round3((double) d.jumpResets / meleeHitsTaken);
        int heals = d.healsUsed + d.enemyHeals;
        if (heals > 0) d.healEfficiency = round3(Math.max(0, (double) (d.healsUsed - d.wastedHeals) / heals));
        return StorageManager.GSON.toJsonTree(d).getAsJsonObject();
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
