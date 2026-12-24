package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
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
import java.util.Locale;
import java.util.function.Function;

/**
 * Deterministic review of a player against the benchmarks of their next tier (HT1 at the top). The benchmark of a
 * tier is a 0..1 score equal to its Skill threshold / 1000: Skill is a weighted average of 0..1 parts, so a player
 * whose parts all reach that score sits at the threshold. Metrics are read over the Skill Score window; one that no
 * fight measured (no totems, no heals) is left out entirely.
 *
 * <p>Each weakness gets one tip. First its variant is picked (the metric, or for some of them what exactly is wrong),
 * then the first of {@code <variant>.<level>.<kit>}, {@code <variant>.<level>}, {@code <variant>.<kit>} and
 * {@code <variant>} among {@link Texts#ADVICE_TIPS}. Overall has no kit part.
 */
public final class PlayerReviewAnalyzer {
    static final int MAX_STRENGTHS = 2;
    public static final int MAX_WEAKNESSES = 3;

    private PlayerReviewAnalyzer() {
    }

    private record Measured(ReviewMetric metric, double value, double score) {
    }

    /** The overall review. */
    public static PlayerReview analyze(PlayerProfile profile, PvpConfig c) {
        return analyze(profile, null, null, c);
    }

    /**
     * The review of one tab.
     *
     * @param profile     for a kit, its projection (see {@code KitStats.project})
     * @param kit         only the metrics of this tab are judged; null for Overall
     * @param overallTier for a projection, the {@link #coachingTier} of the full profile: the tips are written for the
     *                    higher of it and the profile's own tier; null when only that one counts
     */
    public static PlayerReview analyze(PlayerProfile profile, CombatKit kit, PvpTier overallTier, PvpConfig c) {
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
            Double value = m.value(window, c);
            if (value != null && KitView.shows(kit, m.key, true)) {
                measured.add(new Measured(m, value, m.score(value)));
            }
        }
        // Stable sorts keep enum order on ties, so the review is deterministic
        measured.stream().filter(m -> m.score >= targetScore)
                .sorted(Comparator.comparingDouble((Measured m) -> m.score - targetScore).reversed())
                .limit(MAX_STRENGTHS).forEach(m -> r.strengths.add(result(m, targetScore)));
        measured.stream().filter(m -> m.score < targetScore)
                .sorted(Comparator.comparingDouble((Measured m) -> targetScore - m.score).reversed())
                .limit(MAX_WEAKNESSES).forEach(m -> r.weaknesses.add(result(m, targetScore)));

        if (r.fightsToRank != null) r.advice.add(Texts.ADVICE_RANK_UP.of(r.fightsToRank));
        if (window.isEmpty()) r.advice.add(Texts.ADVICE_NO_FIGHTS.of());
        CoachLevel level = CoachLevel.of(overallTier != null && overallTier.ordinal() > base.ordinal()
                ? overallTier : base);
        boolean highTier = r.targetTier.ordinal() >= PvpTier.LT2.ordinal();
        for (PlayerReview.MetricResult w : r.weaknesses) {
            r.advice.add(Texts.ADVICE_LINE.of(Texts.metric(w.metric, w.label).of(),
                    advice(w.metric, window, kit, level, highTier)));
        }
        Msg debuffs = debuffTip(window);
        if (debuffs != null) r.advice.add(debuffs);
        if (!window.isEmpty() && r.weaknesses.isEmpty()) {
            r.advice.add(r.nextTier == null ? Texts.ADVICE_ALL_AT_TOP.of() : Texts.ADVICE_ALL_AT_TARGET.of(r.targetTier));
        }
        r.advice.forEach(m -> r.recommendations.add(m.english()));
        return r;
    }

    private static PlayerReview.MetricResult result(Measured m, double targetScore) {
        PlayerReview.MetricResult r = new PlayerReview.MetricResult();
        r.metric = m.metric.key;
        r.label = m.metric.label.english();
        r.unit = m.metric.unit;
        boolean ticks = m.metric.unit.equals("ticks");
        double target = m.metric.valueForScore(targetScore);
        r.valueText = format(m.value, r.unit);
        r.targetText = format(target, r.unit);
        r.gapText = format(Math.abs(m.value - target), r.unit);
        r.value = ticks ? round(m.value) : round3(m.value);
        r.target = ticks ? round(target) : round3(target);
        r.gap = ticks ? round(Math.abs(r.value - r.target)) : round3(Math.abs(r.value - r.target));
        return r;
    }

    /** The tier a player is coached at: their own, or for UNRANKED the one their Skill Score would give. */
    public static PvpTier coachingTier(PlayerProfile profile, PvpConfig c) {
        PvpTier tier = PvpTier.of(profile, c);
        return tier == PvpTier.UNRANKED ? PvpTier.forSkill(profile.skill, c) : tier;
    }

    /** One concrete tip per weakness; the values themselves are in the weakness right above it. */
    private static Msg advice(String metric, List<FightSample> window, CombatKit kit, CoachLevel level,
                              boolean highTier) {
        return switch (metric) {
            case "retotem" -> {
                int failed = window.stream().mapToInt(f -> f.failedRetotems).sum();
                yield failed == 0 ? tip("retotem", level, kit) : tip("retotem_failed", level, kit, failed);
            }
            // A sword fighter has no shield to raise, whatever an old fight may say
            case "defense" -> tip(kit == CombatKit.SWORD || !carriesShield(window) ? "defense_no_shield" : "defense",
                    level, kit);
            case "mechanics" -> mechanicsTip(window, kit, level, highTier);
            default -> tip(metric, level, kit);
        };
    }

    /** The most specific text there is. A combination without one is a bug, which {@code CoachingTest} rules out. */
    private static Msg tip(String variant, CoachLevel level, CombatKit kit, Object... args) {
        String atLevel = variant + "." + level.key;
        List<String> keys = kit == null ? List.of(atLevel, variant)
                : List.of(atLevel + "." + kit.key, atLevel, variant + "." + kit.key, variant);
        for (String key : keys) {
            Text text = Texts.ADVICE_TIPS.get(key);
            if (text != null) return text.of(args);
        }
        throw new IllegalStateException("No tip for " + variant + " at " + level.key + " for " + kit);
    }

    /** Fights from before the kit was tracked say nothing; with only those, the player may well have a shield. */
    private static boolean carriesShield(List<FightSample> window) {
        return window.stream().anyMatch(f -> Boolean.TRUE.equals(f.shieldInKit))
                || window.stream().allMatch(f -> f.shieldInKit == null);
    }

    /** Debuffs thrown over the window before they are worth a tip, and the share of bad ones that earns it. */
    private static final int MIN_DEBUFFS = 3;
    private static final double BAD_DEBUFF_RATE = 0.4;

    /** Not a metric of its own, so the tip does not wait for Mechanics to be a weakness; null when all is well. */
    private static Msg debuffTip(List<FightSample> window) {
        int thrown = window.stream().mapToInt(f -> f.debuffsThrown).sum();
        int missed = window.stream().mapToInt(f -> f.debuffMisses).sum();
        int self = window.stream().mapToInt(f -> f.selfDebuffs).sum();
        if (thrown < MIN_DEBUFFS || Math.max(missed, self) < BAD_DEBUFF_RATE * thrown) return null;
        return self >= missed ? Texts.ADVICE_DEBUFF_SELF.of(self, thrown) : Texts.ADVICE_DEBUFF_MISS.of(missed, thrown);
    }

    /** From this score a style carries a player. */
    static final double STRONG_STYLE = 0.6;

    /**
     * Crits and combos are two styles and one is enough, so a player is never told to fix the weaker one while the
     * other is strong. Only towards the top tiers is the second style offered as room to grow. With a crystal, a mace
     * or a spear the fight turns on neither, so those tabs talk about their techniques.
     */
    private static Msg mechanicsTip(List<FightSample> window, CombatKit kit, CoachLevel level, boolean highTier) {
        if (kit == CombatKit.CRYSTAL || kit == CombatKit.MACE || kit == CombatKit.SPEAR) {
            return tip("techniques", level, kit);
        }
        double crits = critStyle(window);
        double combos = comboStyle(window);
        if (Math.max(crits, combos) >= STRONG_STYLE) {
            if (highTier && Math.min(crits, combos) < STRONG_STYLE) {
                return tip(crits > combos ? "second_combo" : "second_crits", level, kit);
            }
            // SMP is played with and without a spear: only those who use one hear about it
            return tip("techniques", level, kit == CombatKit.SMP && usesSpear(window) ? CombatKit.SPEAR : kit);
        }
        // No style yet: build on the one the player leans to, crits when there is no clear lean
        if (combos > crits + 0.1) {
            return tip("combos", level, kit,
                    String.format(Locale.ROOT, "%.1f", mean(window, f -> (double) f.maxCombo)));
        }
        return tip("crits", level, kit, Math.round(mean(window, f -> f.critRate) * 100) + "%");
    }

    /** At least half of the fights had a spear technique. */
    private static boolean usesSpear(List<FightSample> window) {
        long spear = window.stream().filter(f -> f.techniques != null
                && DossierView.SPEAR_TECHNIQUES.stream().anyMatch(f.techniques::containsKey)).count();
        return 2 * spear >= window.size();
    }

    /** Mean crit score of the window; fights from before it was stored fall back to the crit rate. */
    static double critStyle(List<FightSample> window) {
        return mean(window, f -> f.critScore != null ? f.critScore : SkillCalculator.critScore(f.critRate));
    }

    /** Mean combo score of the window; fights from before it was stored fall back to the longest streak. */
    static double comboStyle(List<FightSample> window) {
        return mean(window, f -> f.comboScore != null ? f.comboScore : SkillCalculator.comboLength(f.maxCombo));
    }

    private static double mean(List<FightSample> window, Function<FightSample, Double> value) {
        Double mean = FightProcessor.weightedMean(window, value, f -> 1);
        return mean == null ? 0 : mean;
    }

    /** "Damage ratio 80%": a translated metric label and its value. */
    public static Msg labelled(PlayerReview.MetricResult m) {
        return Texts.LABELLED.of(Texts.metric(m.metric, m.label).of(), m.valueText);
    }

    /** Ratios as a percentage, ticks as "N ticks". Pass the exact value, never a rounded one. */
    static Msg format(double value, String unit) {
        return unit.equals("ticks") ? Texts.TICKS.of(String.format(Locale.ROOT, "%.1f", value))
                : Msg.literal(Math.round(value * 100) + "%");
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
