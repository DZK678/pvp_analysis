package dev.pvpanalysis;

import com.google.gson.JsonObject;
import dev.pvpanalysis.core.config.ConfigManager;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.export.DossierBuilder;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TierReviewTest {
    private final PvpConfig c = new PvpConfig();

    private static FightSample sample(double all) {
        FightSample s = new FightSample();
        s.damageRatio = s.mechanics = s.efficiency = s.consistency = all;
        s.critRate = 0.5;
        s.maxCombo = 4;
        return s;
    }

    /** A ranked profile whose Skill comes from the given samples. */
    private PlayerProfile profile(List<FightSample> samples) {
        PlayerProfile p = new PlayerProfile(UUID.randomUUID(), "Alex", 1000);
        p.samples.addAll(samples);
        p.validFights = samples.size();
        FightProcessor.recompute(p, c);
        return p;
    }

    private static List<String> metrics(List<PlayerReview.MetricResult> results) {
        return results.stream().map(m -> m.metric).toList();
    }

    @Test
    void skillMapsToTiersByThreshold() {
        String[] names = {"LT6", "MT6", "HT6", "LT5", "MT5", "HT5", "LT4", "MT4", "HT4", "LT3", "MT3", "HT3",
                "LT2", "MT2", "HT2", "LT1", "MT1", "HT1"};
        double[] thresholds = {0, 90, 175, 250, 320, 385, 450, 510, 570, 630, 685, 735, 785, 830, 870, 905, 930, 950};
        assertEquals(List.of(names), java.util.Arrays.stream(PvpTier.ranked()).map(Enum::name).toList());
        for (int i = 0; i < names.length; i++) {
            PvpTier tier = PvpTier.valueOf(names[i]);
            assertEquals(thresholds[i], tier.threshold(c), names[i]);
            assertEquals(tier, PvpTier.forSkill(thresholds[i], c), "at the threshold of " + names[i]);
            if (i > 0) {
                assertEquals(PvpTier.valueOf(names[i - 1]), PvpTier.forSkill(thresholds[i] - 0.01, c),
                        "just below " + names[i]);
            }
        }
        assertEquals(PvpTier.HT1, PvpTier.forSkill(1000, c));

        PvpTier walk = PvpTier.LT6;
        for (int i = 1; i < names.length; i++) {
            walk = walk.next();
            assertEquals(names[i], walk.name());
        }
        assertNull(walk.next(), "HT1 is the top");
        assertNull(PvpTier.UNRANKED.next());
    }

    /** The middle tiers only split the old ranges: the tier number a Skill Score gives is what it was. */
    @Test
    void middleTiersDoNotMoveAnyoneToAnotherNumber() {
        String[] oldNames = {"LT6", "HT6", "LT5", "HT5", "LT4", "HT4", "LT3", "HT3", "LT2", "HT2", "LT1", "HT1"};
        double[] oldThresholds = {0, 150, 250, 350, 450, 540, 630, 710, 785, 850, 905, 950};
        for (int skill = 0; skill <= 1000; skill++) {
            String old = oldNames[0];
            for (int i = 0; i < oldNames.length; i++) if (skill >= oldThresholds[i]) old = oldNames[i];
            assertEquals(old.substring(2), PvpTier.forSkill(skill, c).name().substring(2), "Skill " + skill);
        }
    }

    @Test
    void defaultStepsNeverGrowTowardsTheTop() {
        PvpTier[] ranked = PvpTier.ranked();
        double previous = Double.MAX_VALUE;
        for (int i = 1; i < ranked.length; i++) {
            double step = ranked[i].threshold(c) - ranked[i - 1].threshold(c);
            assertTrue(step > 0 && step <= previous, "step to " + ranked[i] + " is " + step);
            previous = step;
        }
    }

    @Test
    void tiersAreFoundByName() {
        assertNull(PvpTier.byName(null));
        assertNull(PvpTier.byName("XT9"), "a tier of another mod version");
        assertNull(PvpTier.byName("lt6"));
        assertNull(PvpTier.byName(""));
        assertEquals(PvpTier.UNRANKED, PvpTier.byName("UNRANKED"));
        for (PvpTier t : PvpTier.ranked()) assertEquals(t, PvpTier.byName(t.name()));
    }

    @Test
    void everyTierHasItsOwnColour() {
        java.util.Set<Integer> colours = new java.util.HashSet<>();
        for (PvpTier t : PvpTier.values()) {
            assertTrue(t.color() >= 0 && t.color() <= 0xFFFFFF, t + " is plain RGB");
            assertTrue(colours.add(t.color()), t + " repeats a colour");
        }
        assertEquals(19, colours.size());
    }

    @Test
    void thresholdsAreConfigurable(@TempDir Path dir) {
        ConfigManager config = new ConfigManager(dir.resolve("c.json"));
        config.load();
        assertNull(config.set("tierThresholds.HT6", "200"));
        assertEquals(PvpTier.MT6, PvpTier.forSkill(180, config.get()));
        assertEquals("200.0", config.display("tierThresholds.HT6"));
        assertNotNull(config.set("tierThresholds.HT6", "260"), "must stay below LT5");
        assertNotNull(config.set("tierThresholds.HT1", "1200"), "0..1000");
        assertNotNull(config.set("minFightsForTier", "-1"));
        c.tierThresholds.remove("LT3");
        assertNotNull(c.validate(), "every tier needs a threshold");
    }

    @Test
    void fewValidFightsAreUnranked() {
        PlayerProfile p = profile(List.of(sample(0.72), sample(0.72)));
        assertEquals(PvpTier.UNRANKED, PvpTier.of(p, c));
        PlayerReview r = PlayerReviewAnalyzer.analyze(p, c);
        assertEquals(PvpTier.UNRANKED, r.currentTier);
        assertEquals(PvpTier.MT3, r.provisionalTier);
        assertEquals(PvpTier.HT3, r.nextTier);
        assertEquals(3, r.fightsToRank);
        assertTrue(r.recommendations.get(0).contains("3"), r.recommendations.get(0));

        c.minFightsForTier = 2;
        assertEquals(PvpTier.MT3, PvpTier.of(p, c));
        assertNull(PlayerReviewAnalyzer.analyze(p, c).fightsToRank);
    }

    @Test
    void noFightsGivesEmptyReview() {
        PlayerReview r = PlayerReviewAnalyzer.analyze(new PlayerProfile(UUID.randomUUID(), "New", 1000), c);
        assertEquals(PvpTier.UNRANKED, r.currentTier);
        assertTrue(r.strengths.isEmpty());
        assertTrue(r.weaknesses.isEmpty());
        assertFalse(r.recommendations.isEmpty());
    }

    @Test
    void unmeasuredMetricsAreNeverWeaknesses() {
        // Skill 600 (HT4) -> next tier LT3 at 630; no totems, heals, shields or melee swings measured
        List<FightSample> fights = List.of(sample(0.6), sample(0.6), sample(0.6), sample(0.6), sample(0.6));
        PlayerReview r = PlayerReviewAnalyzer.analyze(profile(fights), c);
        assertEquals(PvpTier.HT4, r.currentTier);
        assertEquals(PvpTier.LT3, r.nextTier);
        assertEquals(30, r.pointsToNextTier, 1e-9);
        List<String> all = new java.util.ArrayList<>(metrics(r.weaknesses));
        all.addAll(metrics(r.strengths));
        for (String m : List.of("retotem", "heal_efficiency", "defense", "attack_charge")) {
            assertFalse(all.contains(m), m + " was not measured");
        }
        assertEquals(List.of("damage_ratio", "mechanics", "consistency"), metrics(r.weaknesses));
    }

    @Test
    void weaknessesAreSortedByGapWithExactNumbers() {
        List<FightSample> fights = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            FightSample s = sample(0.6);
            s.damageRatio = 0.7;     // above LT3's 0.63: strength
            s.consistency = 0.5;     // gap 0.13
            s.mechanics = 0.62;      // gap 0.01
            s.avgAttackCharge = 0.6; // score 0.25, gap 0.38: the worst
            s.chargedHits = 10;
            s.avgRetotemTicks = 30.0; // score 0.28, gap 0.35
            s.retotems = 1;
            s.healEfficiency = 1.0;  // strength
            fights.add(s);
        }
        PlayerProfile p = profile(fights);
        PlayerReview r = PlayerReviewAnalyzer.analyze(p, c);
        assertEquals(PvpTier.LT3, r.targetTier);
        assertEquals(List.of("attack_charge", "retotem", "consistency"), metrics(r.weaknesses));
        assertEquals(List.of("heal_efficiency", "damage_ratio"), metrics(r.strengths));

        PlayerReview.MetricResult charge = r.weaknesses.get(0);
        assertEquals(0.6, charge.value, 1e-9);
        assertEquals(0.752, charge.target, 1e-9); // 0.5 + 0.4 * 0.63
        assertEquals(0.152, charge.gap, 1e-9);
        PlayerReview.MetricResult retotem = r.weaknesses.get(1);
        assertEquals("ticks", retotem.unit);
        assertEquals(30, retotem.value, 1e-9);
        assertEquals(17.32, retotem.target, 1e-9); // 40 - 36 * 0.63
        assertEquals(3, r.recommendations.size());
        // The tips follow the weaknesses, which carry the numbers
        assertEquals("60%", charge.valueText.english());
        assertEquals("75%", charge.targetText.english());
        assertEquals(List.of("attack_charge.intermediate", "retotem.intermediate", "consistency.intermediate"),
                Tips.of(r));
    }

    @Test
    void topTierIsComparedWithHt1() {
        List<FightSample> fights = List.of(sample(0.97), sample(0.97), sample(0.97), sample(0.97), sample(0.97));
        PlayerReview r = PlayerReviewAnalyzer.analyze(profile(fights), c);
        assertEquals(PvpTier.HT1, r.currentTier);
        assertNull(r.nextTier);
        assertNull(r.pointsToNextTier);
        assertEquals(PvpTier.HT1, r.targetTier);
        assertTrue(r.weaknesses.isEmpty());
        assertEquals(2, r.strengths.size());
    }

    @Test
    void dossierCarriesTheReview() {
        PlayerProfile p = profile(List.of(sample(0.6), sample(0.6), sample(0.6), sample(0.6), sample(0.6)));
        JsonObject d = DossierBuilder.build(p, List.of(), 7, 0, PlayerReviewAnalyzer.analyze(p, c), null);
        assertEquals("HT4", d.get("tier").getAsString());
        assertEquals("LT3", d.get("next_tier").getAsString());
        assertEquals(30, d.get("points_to_next_tier").getAsDouble(), 1e-9);
        assertEquals("damage_ratio", d.getAsJsonArray("weaknesses").get(0).getAsJsonObject()
                .get("metric").getAsString());
        assertTrue(d.has("strengths") && d.has("recommendations"));
        assertFalse(DossierBuilder.build(p, List.of(), 7, 0).has("tier"));
    }

    /** Good at everything except Mechanics, with no crits at all. */
    private PlayerReview reviewWithoutCrits(double comboStyle, int maxCombo) {
        List<FightSample> fights = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            FightSample s = sample(0.8);
            s.mechanics = 0.3;
            s.critRate = 0.05;
            s.maxCombo = maxCombo;
            s.style.put("combo", comboStyle);
            fights.add(s);
        }
        return PlayerReviewAnalyzer.analyze(profile(fights), c);
    }

    @Test
    void comboFighterIsNotToldToLandCrits() {
        PlayerReview combo = reviewWithoutCrits(0.8, 5);
        assertTrue(metrics(combo.weaknesses).contains("mechanics"), "still a weakness, only the tip differs");
        assertFalse(Tips.has(combo, "crits"), Tips.of(combo).toString());

        PlayerReview other = reviewWithoutCrits(0.2, 2);
        assertTrue(Tips.has(other, "crits"), Tips.of(other).toString());
    }

    /** Both panels of the menu, and the tips, quote one metric: rounding to 0.625 first would make 62.47% a 63%. */
    @Test
    void metricsAndReviewRoundPercentagesTheSameWay() {
        FightSample s = sample(0.9);
        s.defense = 0.62467;
        PlayerProfile p = profile(List.of(s));
        PlayerReview r = PlayerReviewAnalyzer.analyze(p, c);
        DossierView v = DossierView.of(p, r, c);
        assertEquals("62%", shown(v, "defense"));
        assertEquals("62%", v.weaknesses().get(0).value().english());
        assertEquals("62%", r.weaknesses.get(0).valueText.english(), "what chat and menus quote");
        assertTrue(Tips.has(r, "defense"), Tips.of(r).toString());
        assertEquals(0.625, r.weaknesses.get(0).value, 1e-9, "the JSON keeps three decimals");

        for (int i = 0; i <= 1000; i++) {
            double x = i / 1000.0 + 0.00047;
            FightSample f = sample(x);
            f.defense = f.healEfficiency = f.avgAttackCharge = x;
            f.chargedHits = 1;
            f.avgRetotemTicks = 4 + 36 * x;
            f.retotems = 1;
            PlayerProfile q = profile(List.of(f));
            DossierView w = DossierView.of(q, PlayerReviewAnalyzer.analyze(q, c), c);
            java.util.stream.Stream.concat(w.strengths().stream(), w.weaknesses().stream()).forEach(insight ->
                    assertEquals(shown(w, insight.key()), insight.value().english(), insight.key() + " at " + x));
        }
    }

    private static String shown(DossierView v, String metric) {
        return v.metrics().stream().filter(m -> m.key().equals(metric)).findFirst().orElseThrow().value().english();
    }

    /** 62.96% against a target of 63%: a weakness on the right may not be green on the left. */
    @Test
    void colourAgreesWithTheReviewRightBelowTheTarget() {
        List<FightSample> fights = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            FightSample s = sample(0.6);
            s.defense = 0.6296;
            fights.add(s);
        }
        PlayerProfile p = profile(fights);
        DossierView v = DossierView.of(p, PlayerReviewAnalyzer.analyze(p, c), c);
        assertEquals(0.63, v.targetScore(), 1e-9);
        assertTrue(v.metrics().stream().filter(m -> m.key().equals("defense")).findFirst().orElseThrow().score()
                < v.targetScore());
    }
}
