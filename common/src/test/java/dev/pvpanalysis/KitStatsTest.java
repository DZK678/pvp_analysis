package dev.pvpanalysis;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.KitStats;
import dev.pvpanalysis.core.rating.KitStats.Confidence;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.core.storage.StorageManager;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitStatsTest {
    private final PvpConfig c = new PvpConfig();

    static PlayerProfile player() {
        PlayerProfile p = new PlayerProfile(new UUID(0, 7), "Alex", 1000);
        p.elo = 1100;
        p.peakElo = 1150;
        return p;
    }

    /** Adds one fight the way FightProcessor does; {@code level} is every part of its score. */
    static FightSample add(PlayerProfile p, CombatKit kit, Outcome outcome, double level, double weight) {
        FightSample s = new FightSample();
        s.timestamp = 1_000 + p.samples.size();
        s.kit = kit;
        s.outcome = outcome;
        s.weight = weight;
        s.damageRatio = s.mechanics = s.efficiency = s.consistency = level;
        p.samples.add(s);
        p.validFights++;
        switch (outcome) {
            case WIN -> p.wins++;
            case LOSS -> p.losses++;
            case DRAW -> p.draws++;
        }
        return s;
    }

    static void add(PlayerProfile p, CombatKit kit, int fights, double level) {
        for (int i = 0; i < fights; i++) add(p, kit, Outcome.WIN, level, 1);
    }

    private static String json(PlayerProfile p) {
        return StorageManager.GSON.toJson(p);
    }

    @Test
    void countsOnlyTheFightsOfTheKit() {
        PlayerProfile p = player();
        add(p, CombatKit.MACE, Outcome.WIN, 0.8, 1).techniques = Map.of("stun_slam", 2);
        add(p, CombatKit.MACE, Outcome.LOSS, 0.8, 1).techniques = Map.of("stun_slam", 1, "mace_block", 1);
        add(p, CombatKit.MACE, Outcome.DRAW, 0.8, 1);
        add(p, CombatKit.SWORD, Outcome.WIN, 0.3, 1).techniques = Map.of("combo", 5);
        FightSample unknown = add(p, null, Outcome.WIN, 0.1, 1);
        FightProcessor.recompute(p, c);

        PlayerProfile mace = KitStats.project(p, CombatKit.MACE, c);
        assertEquals(p.uuid, mace.uuid);
        assertEquals("Alex", mace.name);
        assertEquals(1100, mace.elo);
        assertEquals(1150, mace.peakElo);
        assertEquals(p.samples.subList(0, 3), mace.samples);
        assertSame(p.samples.get(0), mace.samples.get(0), "samples are shared, not copied");
        assertEquals(List.of(3, 1, 1, 1), List.of(mace.validFights, mace.wins, mace.losses, mace.draws));
        assertEquals(Map.of("stun_slam", 3, "mace_block", 1), mace.techniqueTotals);
        assertEquals(800, mace.skill, 1e-9);
        assertEquals(300, KitStats.project(p, CombatKit.SWORD, c).skill, 1e-9);
        assertTrue(KitStats.project(p, CombatKit.CRYSTAL, c).samples.isEmpty());
        for (CombatKit k : CombatKit.values()) {
            assertTrue(!KitStats.project(p, k, c).samples.contains(unknown), "counts only in Overall");
        }
    }

    @Test
    void originalProfileIsUntouched() {
        PlayerProfile p = player();
        add(p, CombatKit.MACE, 6, 0.8);
        add(p, CombatKit.SWORD, 3, 0.4);
        p.techniqueTotals.put("combo", 4);
        FightProcessor.recompute(p, c);
        String before = json(p);
        PlayerProfile mace = KitStats.project(p, CombatKit.MACE, c);
        mace.samples.clear();
        mace.techniqueTotals.put("combo", 99);
        assertNotSame(p, mace);
        assertEquals(before, json(p));
    }

    @Test
    void repeatFightsCountForSkillButNotForTheRecord() {
        PlayerProfile p = player();
        add(p, CombatKit.SWORD, 5, 0.6);
        FightSample repeat = add(p, CombatKit.SWORD, Outcome.LOSS, 0.1, 0.25);
        repeat.repeat = true;
        repeat.techniques = Map.of("combo", 9);
        PlayerProfile sword = KitStats.project(p, CombatKit.SWORD, c);
        assertEquals(6, sword.samples.size());
        assertEquals(List.of(5, 5, 0), List.of(sword.validFights, sword.wins, sword.losses));
        assertEquals(Map.of(), sword.techniqueTotals);
        assertTrue(sword.skill < 600, "with its low weight: " + sword.skill);
    }

    @Test
    void tooFewFightsStayUnranked() {
        PlayerProfile p = player();
        add(p, CombatKit.MACE, 4, 0.72);
        add(p, CombatKit.SWORD, 5, 0.72);
        PlayerProfile mace = KitStats.project(p, CombatKit.MACE, c);
        assertEquals(PvpTier.UNRANKED, PvpTier.of(mace, c), "whatever the overall tier is");
        DossierView v = DossierView.of(mace, PlayerReviewAnalyzer.analyze(mace, c), c);
        assertEquals("UNRANKED", v.tier());
        assertEquals("MT3", v.provisionalTier());
        assertEquals(1, v.fightsToRank());
        assertEquals(PvpTier.MT3, PvpTier.of(KitStats.project(p, CombatKit.SWORD, c), c));
    }

    @Test
    void withoutATierGateOneFightIsRanked() {
        c.minFightsForTier = 0;
        PlayerProfile p = player();
        add(p, CombatKit.MACE, 1, 0.72);
        PlayerProfile mace = KitStats.project(p, CombatKit.MACE, c);
        assertEquals(PvpTier.MT3, PvpTier.of(mace, c));
        assertEquals(Confidence.MEDIUM, KitStats.confidence(mace.samples, c), "the base is never below 1");
        add(p, CombatKit.MACE, 2, 0.72);
        assertEquals(Confidence.HIGH, KitStats.confidence(KitStats.project(p, CombatKit.MACE, c).samples, c));
        assertEquals(Confidence.LOW, KitStats.confidence(List.of(), c));
    }

    private Confidence confidence(int fights, double weight) {
        PlayerProfile p = player();
        for (int i = 0; i < fights; i++) add(p, CombatKit.SWORD, Outcome.WIN, 0.5, weight);
        return KitStats.confidence(p.samples, c);
    }

    @Test
    void confidenceGrowsWithTheWeightOfTheFights() {
        assertEquals(5, c.minFightsForTier);
        assertEquals(Confidence.LOW, confidence(4, 1));
        assertEquals(Confidence.MEDIUM, confidence(5, 1));
        assertEquals(Confidence.MEDIUM, confidence(14, 1));
        assertEquals(Confidence.HIGH, confidence(15, 1));
        assertEquals(Confidence.LOW, confidence(14, 0.35), "quickdrops say little: 4.9 full fights");
        assertEquals(Confidence.MEDIUM, confidence(15, 0.35));
        assertEquals(Confidence.LOW, confidence(19, 0.25), "and so do repeat opponents");
        assertEquals(Confidence.MEDIUM, confidence(50, 0.1), "0.1 fifty times is 5, also in binary");
        assertEquals(List.of("low", "medium", "high"),
                List.of(Confidence.LOW.key, Confidence.MEDIUM.key, Confidence.HIGH.key));
    }

    @Test
    void dossiersHoldEveryPlayedKitInOrder() {
        PlayerProfile p = player();
        add(p, CombatKit.SWORD, 6, 0.5);
        add(p, CombatKit.CRYSTAL, 2, 0.7);
        add(p, null, Outcome.WIN, 0.5, 1);
        FightProcessor.recompute(p, c);
        KitDossiers d = KitDossiers.of(p, c, "sword");
        assertEquals(DossierView.of(p, PlayerReviewAnalyzer.analyze(p, c), c), d.overall());
        assertEquals(List.of("crystal", "sword"), d.kits().stream().map(KitDossiers.KitTab::key).toList());
        assertEquals(List.of("low", "medium"), d.kits().stream().map(KitDossiers.KitTab::confidence).toList());
        assertEquals("Crystal", d.kits().get(0).label().english());
        assertEquals(2, d.kits().get(0).view().validFights());
        assertEquals(1100, d.kits().get(0).view().elo(), "there is no Elo per kit");
        assertEquals("sword", d.selected());
        assertSame(d.kits().get(1).view(), d.view("sword"));
        assertSame(d.overall(), d.view("overall"));
        assertNull(d.tab("overall"));
        assertNull(d.tab("mace"));
        assertSame(d.overall(), d.view("mace"), "no such tab");
    }

    @Test
    void unknownSelectionFallsBackToOverall() {
        PlayerProfile p = player();
        add(p, CombatKit.SWORD, 1, 0.5);
        for (String key : new String[]{"mace", "nonsense", "", null, "overall"}) {
            assertEquals("overall", KitDossiers.of(p, c, key).selected(), "" + key);
        }
        assertEquals(List.of(), KitDossiers.of(player(), c, "sword").kits());
    }

    @Test
    void overallKeepsEverythingAKitLeavesOut() {
        PlayerProfile p = player();
        add(p, CombatKit.SWORD, 5, 0.5);
        p.losses += 2; // combat logs without a Skill sample
        p.techniqueTotals.putAll(new TreeMap<>(Map.of("combo", 3)));
        FightProcessor.recompute(p, c);
        KitDossiers d = KitDossiers.of(p, c, "overall");
        assertEquals(2, d.overall().losses());
        assertEquals(0, d.view("sword").losses());
    }
}
