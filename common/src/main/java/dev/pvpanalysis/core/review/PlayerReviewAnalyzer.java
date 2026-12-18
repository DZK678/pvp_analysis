package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.rating.SkillCalculator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic review of a player against the benchmarks of their next tier (HT1 at the top). The benchmark of a
 * tier is a 0..1 score equal to its Skill threshold / 1000: Skill is a weighted average of 0..1 parts, so a player
 * whose parts all reach that score sits at the threshold. Metrics are read over the Skill Score window; one that no
 * fight measured (no totems, no heals) is left out entirely.
 */
public final class PlayerReviewAnalyzer {
    static final int MAX_STRENGTHS = 2;
    static final int MAX_WEAKNESSES = 3;

    private PlayerReviewAnalyzer() {
    }

    private record Measured(ReviewMetric metric, double value, double score) {
    }

    public static PlayerReview analyze(PlayerProfile profile, PvpConfig c) {
        PlayerReview r = new PlayerReview();
        r.skill = round(profile.skill);
        r.validFights = profile.validFights;
        r.currentTier = PvpTier.of(profile, c);
        PvpTier base = r.currentTier;
        if (base == PvpTier.UNRANKED) {
            base = PvpTier.forSkill(profile.skill, c);
            r.provisionalTier = base;
            r.fightsToRank = c.minFightsForTier - profile.validFights;
        }
        r.nextTier = base.next();
        r.targetTier = r.nextTier == null ? PvpTier.HT1 : r.nextTier;
        if (r.nextTier != null) r.pointsToNextTier = round(Math.max(0, r.nextTier.threshold(c) - profile.skill));
        double targetScore = r.targetTier.threshold(c) / 1000.0;

        List<FightSample> window = SkillCalculator.window(profile.samples, c);
        List<Measured> measured = new ArrayList<>();
        for (ReviewMetric m : ReviewMetric.values()) {
            Double value = m.value(window);
            if (value != null) measured.add(new Measured(m, value, m.score(value)));
        }
        // Stable sorts keep enum order on ties, so the review is deterministic
        measured.stream().filter(m -> m.score >= targetScore)
                .sorted(Comparator.comparingDouble((Measured m) -> m.score - targetScore).reversed())
                .limit(MAX_STRENGTHS).forEach(m -> r.strengths.add(result(m, targetScore)));
        measured.stream().filter(m -> m.score < targetScore)
                .sorted(Comparator.comparingDouble((Measured m) -> targetScore - m.score).reversed())
                .limit(MAX_WEAKNESSES).forEach(m -> r.weaknesses.add(result(m, targetScore)));

        if (r.fightsToRank != null) {
            r.recommendations.add(String.format(Locale.ROOT,
                    "Зіграй ще %d валідних боїв, щоб отримати тір.", r.fightsToRank));
        }
        if (window.isEmpty()) {
            r.recommendations.add("Ще немає зарахованих боїв: зіграй кілька чесних боїв, щоб з'явився розбір.");
        }
        for (PlayerReview.MetricResult w : r.weaknesses) r.recommendations.add(advice(w, window));
        if (!window.isEmpty() && r.weaknesses.isEmpty()) {
            r.recommendations.add(r.nextTier == null
                    ? "Усі виміряні метрики на рівні HT1: тримай форму й стабільність."
                    : "Усі виміряні метрики вже на рівні " + r.targetTier
                    + ": набирай Skill Score, вигравай бої з мінімумом отриманої шкоди.");
        }
        return r;
    }

    private static PlayerReview.MetricResult result(Measured m, double targetScore) {
        PlayerReview.MetricResult r = new PlayerReview.MetricResult();
        r.metric = m.metric.key;
        r.label = m.metric.label;
        r.unit = m.metric.unit;
        boolean ticks = m.metric.unit.equals("ticks");
        r.value = ticks ? round(m.value) : round3(m.value);
        r.target = ticks ? round(m.metric.valueForScore(targetScore)) : round3(m.metric.valueForScore(targetScore));
        r.gap = ticks ? round(Math.abs(r.value - r.target)) : round3(Math.abs(r.value - r.target));
        return r;
    }

    /** One concrete tip per weakness, quoting the current value and the target. */
    static String advice(PlayerReview.MetricResult w, List<FightSample> window) {
        String now = format(w.value, w.unit);
        String need = format(w.target, w.unit);
        return switch (w.metric) {
            case "damage_ratio" -> "Розмін шкоди " + now + " → треба " + need
                    + ": не розмінюйся ударами, відходь після комбо й не бий, поки ворог має перевагу в позиції.";
            case "attack_charge" -> "Заряд атаки " + now + " → треба " + need
                    + ": не спам кліками, бий у ритм перезарядки зброї (повна смужка під прицілом).";
            case "mechanics" -> mechanicsAdvice(now, need, window);
            case "defense" -> "Захист " + now + " → треба " + need
                    + ": піднімай щит перед самим ударом (парирування), а при отриманні удару стрибай (jump reset).";
            case "retotem" -> "Ретотем " + now + " → треба " + need
                    + ": тримай тотем у хотбарі й одразу після спрацювання повертай його в ліву руку (клавіша F).";
            case "heal_efficiency" -> "Корисний хіл " + now + " → треба " + need
                    + ": не їж яблука й не пий лікування з майже повним HP, не кидай зілля лікування під ворога.";
            case "consistency" -> "Стабільність " + now + " → треба " + need
                    + ": доводь вигідні бої до перемоги й виходь із програшних вчасно, а не на останньому серці.";
            default -> w.label + ": " + now + " → треба " + need + ".";
        };
    }

    private static String mechanicsAdvice(String now, String need, List<FightSample> window) {
        Double crits = FightProcessor.weightedMean(window, f -> f.critRate, f -> 1);
        Double combo = FightProcessor.weightedMean(window, f -> (double) f.maxCombo, f -> 1);
        String tip;
        if (crits != null && crits < 0.4) {
            tip = "більше критів: бий у падінні після стрибка (зараз крити " + Math.round(crits * 100) + "%)";
        } else if (combo != null && combo < 3) {
            tip = "будуй комбо: 3+ удари поспіль без відповіді (зараз у середньому "
                    + String.format(Locale.ROOT, "%.1f", combo) + ")";
        } else {
            tip = "додай техніки: Stun Slam, Shield Punish, Breach Swap, Wind Charge з булавою";
        }
        return "Механіка " + now + " → треба " + need + ": " + tip + ".";
    }

    /** Ratios as percent, ticks as ticks. */
    public static String format(double value, String unit) {
        return unit.equals("ticks") ? String.format(Locale.ROOT, "%.1f тіків", value) : Math.round(value * 100) + "%";
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
