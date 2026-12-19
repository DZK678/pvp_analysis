package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Text;
import dev.pvpanalysis.core.text.Texts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything the dossier menus show for one player, already formatted, so the client screen and the server chest
 * menu render the same numbers. Sent to modded clients in {@code OpenDossierPayload}.
 *
 * @param tier             current tier name, or UNRANKED
 * @param provisionalTier  only for UNRANKED: the tier the Skill Score would give
 * @param fightsToRank     only for UNRANKED: valid fights still needed
 * @param nextTier         the tier above the current (or provisional) one; null at HT1
 * @param targetTier       tier whose benchmarks the review compared: the next tier, or HT1 at the top
 * @param tierProgress     0..1 between the current tier's threshold and the next one; 1 at HT1
 * @param pointsToNextTier Skill Score still missing for the next tier; null at HT1
 * @param targetScore      the target tier's benchmark on the 0..1 metric score scale
 */
public record DossierView(
        UUID uuid,
        String name,
        String tier,
        String provisionalTier,
        Integer fightsToRank,
        String nextTier,
        String targetTier,
        double tierProgress,
        Double pointsToNextTier,
        double skill,
        double elo,
        double peakElo,
        int validFights,
        int wins,
        int losses,
        int draws,
        double targetScore,
        List<Msg> styleTags,
        List<Metric> metrics,
        List<Insight> strengths,
        List<Insight> weaknesses,
        List<Msg> recommendations) {

    /** Mace techniques, as lowercase {@code Technique} names. */
    static final List<String> MACE_TECHNIQUES =
            List.of("stun_slam", "wind_charge_mace", "elytra_mace", "wind_burst_chain", "pearl_mace", "breach_swap");
    static final List<String> SPEAR_TECHNIQUES = List.of("spear_jab", "spear_charge", "spear_lunge",
            "spear_mace_combo");

    /**
     * One row of the core metrics.
     *
     * @param key    stable key, such as damage_ratio
     * @param label  translatable label
     * @param value  formatted value; null when no fight measured it
     * @param score  0..1, comparable with {@link DossierView#targetScore}; null when not scored
     * @param details extra lines such as per-technique counts; empty when there are none
     */
    public record Metric(String key, Msg label, Msg value, Double score, List<Msg> details) {
        public boolean measured() {
            return value != null;
        }
    }

    /** A strength or weakness from the review, formatted. The gap is the lead or the shortfall. */
    public record Insight(String key, Msg label, Msg value, Msg target, Msg gap) {
    }

    public static DossierView of(PlayerProfile p, PlayerReview r, PvpConfig c) {
        PvpTier base = r.provisionalTier != null ? r.provisionalTier : r.currentTier;
        double progress = 1;
        if (r.nextTier != null) {
            double from = base.threshold(c);
            double to = r.nextTier.threshold(c);
            progress = to <= from ? 1 : Math.max(0, Math.min(1, (p.skill - from) / (to - from)));
        }
        return new DossierView(p.uuid, p.name, r.currentTier.name(),
                r.provisionalTier == null ? null : r.provisionalTier.name(), r.fightsToRank,
                r.nextTier == null ? null : r.nextTier.name(), r.targetTier.name(), round3(progress),
                r.pointsToNextTier, round(p.skill), round(p.elo), round(p.peakElo),
                p.validFights, p.wins, p.losses, p.draws, r.targetTier.threshold(c) / 1000.0,
                p.style.tags().stream().map(Texts::styleTag).toList(), metrics(p, r.targetTier.threshold(c) / 1000.0, c),
                r.strengths.stream().map(DossierView::insight).toList(),
                r.weaknesses.stream().map(DossierView::insight).toList(),
                List.copyOf(r.advice));
    }

    private static Insight insight(PlayerReview.MetricResult m) {
        return new Insight(m.metric, Texts.metric(m.metric, m.label).of(),
                PlayerReviewAnalyzer.format(m.value, m.unit), PlayerReviewAnalyzer.format(m.target, m.unit),
                PlayerReviewAnalyzer.format(m.gap, m.unit));
    }

    private static List<Metric> metrics(PlayerProfile p, double targetScore, PvpConfig c) {
        List<FightSample> window = SkillCalculator.window(p.samples, c);
        List<Metric> out = new ArrayList<>();
        out.add(review(ReviewMetric.DAMAGE_RATIO, window, c));
        out.add(review(ReviewMetric.ATTACK_CHARGE, window, c));
        Double crits = FightProcessor.weightedMean(window, f -> f.critRate, f -> 1);
        out.add(new Metric("crit_rate", Texts.METRIC_CRIT_RATE.of(), crits == null ? null : Msg.literal(pct(crits)),
                critScore(window, targetScore), List.of()));
        out.add(review(ReviewMetric.DEFENSE, window, c));
        int parries = p.techniqueTotals.getOrDefault("shield_parry", 0);
        out.add(new Metric("shield_parries", Texts.METRIC_SHIELD_PARRIES.of(),
                parries == 0 ? null : Msg.literal(String.valueOf(parries)),
                null, List.of()));
        out.add(review(ReviewMetric.RETOTEM, window, c));
        out.add(review(ReviewMetric.HEAL_EFFICIENCY, window, c));
        out.add(review(ReviewMetric.MECHANICS, window, c));
        out.add(review(ReviewMetric.CONSISTENCY, window, c));
        out.add(techniques("mace_techniques", Texts.METRIC_MACE, MACE_TECHNIQUES, p.techniqueTotals));
        out.add(techniques("spear_techniques", Texts.METRIC_SPEAR, SPEAR_TECHNIQUES, p.techniqueTotals));
        return out;
    }

    /**
     * Crits as Mechanics sees them. Null, so without a bar or a colour, when they are below the target but strong
     * combos carry the style: the weaker style is no failure, and the review does not call it one either.
     */
    private static Double critScore(List<FightSample> window, double targetScore) {
        if (window.isEmpty()) return null;
        double crits = PlayerReviewAnalyzer.critStyle(window);
        double combos = PlayerReviewAnalyzer.comboStyle(window);
        boolean carriedByCombos = combos >= PlayerReviewAnalyzer.STRONG_STYLE && combos > crits;
        return carriedByCombos && crits < targetScore ? null : round3(crits);
    }

    private static Metric review(ReviewMetric m, List<FightSample> window, PvpConfig c) {
        Double value = m.value(window, c);
        if (value == null) return new Metric(m.key, m.label.of(), null, null, List.of());
        return new Metric(m.key, m.label.of(), PlayerReviewAnalyzer.format(value, m.unit), round3(m.score(value)),
                List.of());
    }

    private static Metric techniques(String key, Text label, List<String> names, Map<String, Integer> totals) {
        int sum = names.stream().mapToInt(n -> totals.getOrDefault(n, 0)).sum();
        if (sum == 0) return new Metric(key, label.of(), null, null, List.of());
        List<Msg> details = names.stream().filter(n -> totals.getOrDefault(n, 0) > 0)
                .sorted(Comparator.comparingInt((String n) -> totals.get(n)).reversed())
                .map(n -> Texts.TECHNIQUE_COUNT.of(Texts.technique(n), totals.get(n))).toList();
        return new Metric(key, label.of(), Msg.literal(String.valueOf(sum)), null, details);
    }

    private static String pct(double v) {
        return Math.round(v * 100) + "%";
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
