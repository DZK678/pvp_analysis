package dev.pvpanalysis.core.review;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Text;
import dev.pvpanalysis.core.text.Texts;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.pvpanalysis.core.model.CombatKit.AXE_SHIELD;
import static dev.pvpanalysis.core.model.CombatKit.MACE;
import static dev.pvpanalysis.core.model.CombatKit.SMP;
import static dev.pvpanalysis.core.model.CombatKit.SPEAR;
import static dev.pvpanalysis.core.model.CombatKit.SWORD;
import static dev.pvpanalysis.core.review.CoachLevel.ADVANCED;
import static dev.pvpanalysis.core.review.CoachLevel.BEGINNER;
import static dev.pvpanalysis.core.review.CoachLevel.INTERMEDIATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingTest {
    private static final String PREFIX = "advice.pvp_analysis.";
    private static final Path LANG = Path.of("src/main/resources/assets/pvp_analysis/lang");
    private static final Pattern ARG = Pattern.compile("%(\\d+\\$)?s");

    private final PvpConfig c = new PvpConfig();

    /** A fight in which everything went well; a scenario spoils one thing. */
    private static FightSample perfect() {
        FightSample s = new FightSample();
        s.damageRatio = s.mechanics = s.efficiency = s.consistency = 1;
        s.critRate = s.critScore = s.comboScore = 1.0;
        s.maxCombo = 2;
        s.avgAttackCharge = 0.9;
        s.chargedHits = 10;
        s.avgRetotemTicks = 4.0;
        s.retotems = 1;
        s.defense = s.healEfficiency = 1.0;
        s.shieldInKit = true;
        return s;
    }

    private PlayerProfile profile(PvpTier tier, Consumer<FightSample> change) {
        PlayerProfile p = new PlayerProfile(new UUID(0, 1), "Alex", 1000);
        for (int i = 0; i < 6; i++) {
            FightSample s = perfect();
            change.accept(s);
            p.samples.add(s);
        }
        p.validFights = 6;
        p.skill = tier.threshold(c);
        return p;
    }

    private static void mechanics(FightSample s, double crits, double combos) {
        s.mechanics = 0;
        s.critRate = 0.1;
        s.critScore = crits;
        s.comboScore = combos;
    }

    /** One weak metric each, and every branch of the mechanics tree. */
    private record Scenario(String metric, boolean spear, Consumer<FightSample> change) {
    }

    private static List<Scenario> scenarios() {
        return List.of(
                new Scenario("damage_ratio", false, s -> s.damageRatio = 0),
                new Scenario("attack_charge", false, s -> s.avgAttackCharge = 0.5),
                new Scenario("heal_efficiency", false, s -> s.healEfficiency = 0.0),
                new Scenario("consistency", false, s -> s.consistency = 0),
                new Scenario("retotem", false, s -> s.avgRetotemTicks = 40.0),
                new Scenario("retotem", false, s -> {
                    s.avgRetotemTicks = null;
                    s.retotems = 0;
                    s.failedRetotems = 1;
                }),
                new Scenario("defense", false, s -> s.defense = 0.0),
                new Scenario("defense", false, s -> {
                    s.defense = 0.0;
                    s.shieldInKit = false;
                }),
                new Scenario("mechanics", false, s -> mechanics(s, 0, 0)),
                new Scenario("mechanics", false, s -> mechanics(s, 0, 0.5)),
                new Scenario("mechanics", false, s -> mechanics(s, 0.9, 0.2)),
                new Scenario("mechanics", false, s -> mechanics(s, 0.2, 0.9)),
                new Scenario("mechanics", false, s -> mechanics(s, 0.9, 0.9)),
                new Scenario("mechanics", true, s -> {
                    mechanics(s, 0.9, 0.9);
                    s.techniques = Map.of("spear_jab", 1);
                }));
    }

    /** A tip a player got: on which tab, at which level, and whether they use a spear. */
    private record Got(CombatKit kit, CoachLevel level, boolean spear, String key) {
    }

    /** Every variant on every tab at every level, through the real review. A missing text throws. */
    private List<Got> everyTip() {
        List<Got> got = new ArrayList<>();
        List<CombatKit> tabs = new ArrayList<>();
        tabs.add(null);
        tabs.addAll(List.of(CombatKit.values()));
        List<PvpTier> overallTiers = new ArrayList<>();
        overallTiers.add(null);
        overallTiers.addAll(List.of(PvpTier.LT6, PvpTier.LT4, PvpTier.LT2));
        for (Scenario scenario : scenarios()) {
            for (CombatKit kit : tabs) {
                for (PvpTier own : List.of(PvpTier.LT6, PvpTier.LT4, PvpTier.LT2, PvpTier.HT1)) {
                    for (PvpTier overall : overallTiers) {
                        if (kit == null && overall != null) continue;
                        PlayerReview r = PlayerReviewAnalyzer.analyze(profile(own, scenario.change), kit, overall, c);
                        CoachLevel level = CoachLevel.of(overall != null && overall.ordinal() > own.ordinal()
                                ? overall : own);
                        List<String> tips = tips(r);
                        assertEquals(KitView.shows(kit, scenario.metric, true) ? 1 : 0, tips.size(),
                                scenario.metric + " on " + kit);
                        for (String key : tips) {
                            for (CoachLevel other : CoachLevel.values()) {
                                if (other != level) assertFalse(key.contains("." + other.key), key + " at " + level);
                            }
                            got.add(new Got(kit, level, scenario.spear, key));
                        }
                    }
                }
            }
        }
        return got;
    }

    /** The keys of the tips of a review, without the prefix. */
    private static List<String> tips(PlayerReview r) {
        return r.advice.stream().filter(m -> m.key().equals(Texts.ADVICE_LINE.key()))
                .map(m -> ((Msg) m.args().get(1)).key().substring(PREFIX.length())).toList();
    }

    private static String lang(String language, String key) throws IOException {
        JsonObject json = JsonParser.parseString(Files.readString(LANG.resolve(language + ".json"))).getAsJsonObject();
        return json.get(PREFIX + key).getAsString();
    }

    @Test
    void theLevelFollowsTheTier() {
        for (PvpTier t : List.of(PvpTier.LT6, PvpTier.HT5)) assertEquals(BEGINNER, CoachLevel.of(t), t.name());
        for (PvpTier t : List.of(PvpTier.LT4, PvpTier.HT3)) assertEquals(INTERMEDIATE, CoachLevel.of(t), t.name());
        for (PvpTier t : List.of(PvpTier.LT2, PvpTier.HT1)) assertEquals(ADVANCED, CoachLevel.of(t), t.name());
        assertEquals(List.of("beginner", "intermediate", "advanced"),
                List.of(BEGINNER.key, INTERMEDIATE.key, ADVANCED.key));
    }

    @Test
    void theReviewUsesTheLevelOfTheTier() {
        Map<PvpTier, String> levels = Map.of(PvpTier.HT5, "beginner", PvpTier.LT4, "intermediate",
                PvpTier.HT3, "intermediate", PvpTier.LT2, "advanced", PvpTier.HT1, "advanced");
        levels.forEach((tier, level) -> assertEquals(List.of("damage_ratio." + level),
                tips(PlayerReviewAnalyzer.analyze(profile(tier, s -> s.damageRatio = 0), c)), tier.name()));

        // Too few fights for a tier: the provisional one counts
        PlayerProfile unranked = profile(PvpTier.LT4, s -> s.damageRatio = 0);
        unranked.validFights = 2;
        PlayerReview r = PlayerReviewAnalyzer.analyze(unranked, c);
        assertEquals(PvpTier.UNRANKED, r.currentTier);
        assertEquals(List.of("damage_ratio.intermediate"), tips(r));
    }

    @Test
    void aKitTabUsesTheHigherOfTheOverallAndTheKitTier() {
        Consumer<FightSample> weak = s -> s.damageRatio = 0;
        assertEquals(List.of("damage_ratio.advanced.sword"),
                tips(PlayerReviewAnalyzer.analyze(profile(PvpTier.LT6, weak), SWORD, PvpTier.LT2, c)));
        assertEquals(List.of("damage_ratio.intermediate"),
                tips(PlayerReviewAnalyzer.analyze(profile(PvpTier.LT4, weak), SWORD, PvpTier.LT6, c)));
        assertEquals(List.of("damage_ratio.intermediate"),
                tips(PlayerReviewAnalyzer.analyze(profile(PvpTier.LT4, weak), SWORD, null, c)));

        // The target, the gaps and the numbers stay those of the kit
        PlayerReview r = PlayerReviewAnalyzer.analyze(profile(PvpTier.LT6, weak), SWORD, PvpTier.LT2, c);
        assertEquals(PvpTier.MT6, r.targetTier);
    }

    @Test
    void theMenusPassTheOverallTierToTheKitTabs() {
        // Two sword fights, far weaker than the rest
        for (int validFights : new int[]{6, 4}) {
            // With 4 valid fights the player is unranked and the provisional tier counts
            PlayerProfile p = profile(PvpTier.LT2, s -> {
            });
            p.samples.forEach(s -> s.kit = SMP);
            for (int i = 0; i < 2; i++) {
                FightSample s = perfect();
                s.kit = SWORD;
                s.damageRatio = 0;
                s.mechanics = s.consistency = 0.3;
                p.samples.add(s);
            }
            p.validFights = validFights;
            KitDossiers d = KitDossiers.of(p, c, "sword");
            assertTrue(d.view("sword").recommendations().stream().anyMatch(m -> m.key().equals(
                    Texts.ADVICE_LINE.key()) && ((Msg) m.args().get(1)).key().equals(
                    PREFIX + "damage_ratio.advanced.sword")), d.view("sword").recommendations().toString());
        }
    }

    @Test
    void everyTipIsReachableAndNoneIsMissing() {
        Set<String> reached = new TreeSet<>();
        everyTip().forEach(g -> reached.add(g.key));
        assertEquals(new TreeSet<>(Texts.ADVICE_TIPS.keySet()), reached);
    }

    @Test
    void advancedTipsDoNotExplainKeys() throws Exception {
        for (Got g : everyTip()) {
            if (g.level != ADVANCED) continue;
            for (String language : List.of("en_us", "uk_ua")) {
                assertFalse(lang(language, g.key).contains("(F"), g.key);
            }
        }
    }

    @Test
    void aTabNeverMentionsWhatItsKitDoesNotHave() throws Exception {
        for (Got g : everyTip()) {
            String en = lang("en_us", g.key).toLowerCase();
            String uk = lang("uk_ua", g.key).toLowerCase();
            String where = g.key + " on " + g.kit;
            if (g.kit == SWORD) {
                assertFalse(en.contains("shield") || en.contains("totem"), where);
                assertFalse(uk.contains("щит") || uk.contains("тотем"), where);
            }
            if (g.kit == AXE_SHIELD) assertFalse(en.contains("totem") || uk.contains("тотем"), where);
            if (g.kit == SMP) {
                assertFalse(en.contains("mace") || uk.contains("булав"), where);
                if (!g.spear) assertFalse(en.contains("spear") || uk.contains("спис"), where);
            }
        }
    }

    @Test
    void anSmpPlayerWithASpearGetsTheSpearTechniques() {
        Consumer<FightSample> strong = s -> mechanics(s, 0.9, 0.9);
        for (int withSpear = 0; withSpear <= 6; withSpear++) {
            PlayerProfile p = profile(PvpTier.LT4, strong);
            for (int i = 0; i < withSpear; i++) p.samples.get(i).techniques = Map.of("spear_charge", 1);
            String expected = withSpear >= 3 ? "techniques.intermediate.spear" : "techniques.intermediate";
            assertEquals(List.of(expected), tips(PlayerReviewAnalyzer.analyze(p, SMP, null, c)),
                    withSpear + " of 6 fights");
            // Only the SMP tab
            assertEquals(List.of("techniques.intermediate"), tips(PlayerReviewAnalyzer.analyze(p, c)));
        }
    }

    @Test
    void theReportedCase() {
        PlayerProfile p = profile(PvpTier.LT2, s -> {
            s.damageRatio = 0.1;
            s.avgRetotemTicks = 35.0;
            s.defense = 0.1;
        });
        for (CombatKit kit : new CombatKit[]{null, SMP, MACE}) {
            List<String> tips = tips(PlayerReviewAnalyzer.analyze(p, kit, PvpTier.LT2, c));
            assertEquals(3, tips.size());
            assertTrue(tips.stream().allMatch(k -> k.contains(".advanced")), kit + " " + tips);
        }
        List<String> damage = new ArrayList<>();
        for (CombatKit kit : new CombatKit[]{null, SMP, MACE}) {
            damage.addAll(tips(PlayerReviewAnalyzer.analyze(p, kit, PvpTier.LT2, c)).stream()
                    .filter(k -> k.startsWith("damage_ratio")).toList());
        }
        assertEquals(List.of("damage_ratio.advanced", "damage_ratio.advanced.smp", "damage_ratio.advanced.mace"),
                damage);
    }

    @Test
    void aTipIsALineOfTheMetricAndTheText() {
        PlayerReview r = PlayerReviewAnalyzer.analyze(profile(PvpTier.LT2, s -> s.damageRatio = 0), c);
        Msg line = r.advice.get(0);
        assertEquals("pvp_analysis.advice.line", line.key());
        assertEquals("metric.pvp_analysis.damage_ratio", ((Msg) line.args().get(0)).key());
        assertEquals("Damage ratio: " + Texts.ADVICE_TIPS.get("damage_ratio.advanced").english(),
                r.recommendations.get(0));
    }

    @Test
    void theNumbersInATipAreTheValueOfTheMetricItNames() {
        PlayerReview crits = PlayerReviewAnalyzer.analyze(profile(PvpTier.LT4, s -> mechanics(s, 0, 0)), c);
        assertTrue(crits.recommendations.get(0).contains("10%"), crits.recommendations.get(0));
        PlayerReview combos = PlayerReviewAnalyzer.analyze(profile(PvpTier.LT4, s -> mechanics(s, 0, 0.5)), c);
        assertTrue(combos.recommendations.get(0).contains("2.0"), combos.recommendations.get(0));
        PlayerReview deaths = PlayerReviewAnalyzer.analyze(profile(PvpTier.LT4, s -> {
            s.avgRetotemTicks = null;
            s.retotems = 0;
            s.failedRetotems = 1;
        }), c);
        assertTrue(deaths.recommendations.get(0).contains("inventory: 6."), deaths.recommendations.get(0));
    }

    @Test
    void aSparIsJudgedByTheKitOfItsSample() {
        FightRecord.Participant participant = new FightRecord.Participant();
        participant.uuid = new UUID(0, 1);
        participant.name = "Alex";
        participant.outcome = Outcome.WIN;
        participant.fightScore = PvpTier.LT4.threshold(c);
        FightRecord record = new FightRecord();
        record.valid = true;
        record.participants.add(participant);
        FightSample sample = perfect();
        sample.damageRatio = 0;
        sample.avgRetotemTicks = 40.0;
        sample.kit = SWORD;

        List<String> sword = SparReport.of(record, participant, sample, c).advice().stream()
                .filter(m -> m.key().equals(Texts.ADVICE_LINE.key())).map(Msg::english).toList();
        assertEquals(1, sword.size(), "no totem tip for a sword: " + sword);
        sample.kit = null;
        assertEquals(2, SparReport.of(record, participant, sample, c).advice().stream()
                .filter(m -> m.key().equals(Texts.ADVICE_LINE.key())).count(), "no kit: judged like Overall");
    }

    @Test
    void tipsHaveTheSameArgumentsAndFitAMenu() throws Exception {
        for (Map.Entry<String, Text> tip : Texts.ADVICE_TIPS.entrySet()) {
            String en = lang("en_us", tip.getKey());
            String uk = lang("uk_ua", tip.getKey());
            assertEquals(args(en), args(uk), tip.getKey());
            assertTrue(en.length() <= 215, tip.getKey() + " " + en.length());
            assertTrue(uk.length() <= 215, tip.getKey() + " uk " + uk.length());
        }
    }

    private static int args(String format) {
        Matcher m = ARG.matcher(format);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    /** Guards the reach of {@link #everyTip}: the spear tips come from the spear tab and the spear SMP player. */
    @Test
    void theSpearTipsReachBothTabs() {
        List<Got> spear = everyTip().stream().filter(g -> g.key.equals("techniques.beginner.spear")).toList();
        assertTrue(spear.stream().anyMatch(g -> g.kit == SPEAR));
        assertTrue(spear.stream().anyMatch(g -> g.kit == SMP && g.spear));
    }
}
