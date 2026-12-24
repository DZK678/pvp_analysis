package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.CombatStyleProfile;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.rating.StyleCalculator;
import dev.pvpanalysis.core.text.Msg;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static dev.pvpanalysis.core.model.CombatKit.AXE_SHIELD;
import static dev.pvpanalysis.core.model.CombatKit.CRYSTAL;
import static dev.pvpanalysis.core.model.CombatKit.MACE;
import static dev.pvpanalysis.core.model.CombatKit.SMP;
import static dev.pvpanalysis.core.model.CombatKit.SPEAR;
import static dev.pvpanalysis.core.model.CombatKit.SWORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitViewTest {
    private static final List<String> ALL_ROWS = List.of("damage_ratio", "attack_charge", "crit_rate", "defense",
            "shield_parries", "retotem", "heal_efficiency", "mechanics", "consistency", "mace_techniques",
            "spear_techniques");

    private final PvpConfig c = new PvpConfig();

    /** Six fights with every metric measured, all of them equally good or bad. */
    private PlayerProfile player(double level) {
        PlayerProfile p = new PlayerProfile(new UUID(0, 1), "Alex", 1000);
        for (int i = 0; i < 6; i++) {
            FightSample s = new FightSample();
            s.damageRatio = s.mechanics = s.efficiency = s.consistency = level;
            s.critRate = level;
            s.avgAttackCharge = 0.5 + 0.4 * level;
            s.chargedHits = 10;
            s.avgRetotemTicks = 40 - 36 * level;
            s.retotems = 1;
            s.defense = s.healEfficiency = level;
            p.samples.add(s);
        }
        p.validFights = 6;
        p.techniqueTotals.putAll(Map.of("stun_slam", 3, "spear_jab", 2, "shield_parry", 2));
        FightProcessor.recompute(p, c);
        return p;
    }

    private DossierView view(PlayerProfile p, CombatKit kit) {
        return DossierView.of(p, PlayerReviewAnalyzer.analyze(p, kit, null, c), c, kit);
    }

    private static List<String> rows(DossierView v) {
        return v.metrics().stream().map(DossierView.Metric::key).toList();
    }

    private static List<String> without(String... keys) {
        List<String> rows = new ArrayList<>(ALL_ROWS);
        rows.removeAll(List.of(keys));
        return rows;
    }

    /** The table of rows per tab, with every value measured. */
    private static Map<CombatKit, List<String>> measuredRows() {
        return Map.of(
                CRYSTAL, List.of("damage_ratio", "retotem", "heal_efficiency", "mechanics", "consistency"),
                MACE, List.of("damage_ratio", "defense", "shield_parries", "retotem", "heal_efficiency", "mechanics",
                        "consistency", "mace_techniques"),
                SPEAR, List.of("damage_ratio", "attack_charge", "defense", "retotem", "heal_efficiency", "mechanics",
                        "consistency", "spear_techniques"),
                SMP, without("mace_techniques"),
                AXE_SHIELD, List.of("damage_ratio", "attack_charge", "crit_rate", "defense", "shield_parries",
                        "heal_efficiency", "mechanics", "consistency"),
                SWORD, List.of("damage_ratio", "attack_charge", "crit_rate", "defense", "heal_efficiency",
                        "mechanics", "consistency"));
    }

    @Test
    void eachTabHasItsOwnRows() {
        PlayerProfile p = player(0.5);
        assertEquals(ALL_ROWS, rows(view(p, null)), "Overall is complete");
        measuredRows().forEach((kit, rows) -> assertEquals(rows, rows(view(p, kit)), kit.key));
    }

    @Test
    void someRowsNeedAValue() {
        PlayerProfile p = new PlayerProfile(new UUID(0, 2), "New", 1000);
        assertEquals(ALL_ROWS, rows(view(p, null)), "Overall keeps its grey rows");
        measuredRows().forEach((kit, rows) -> {
            List<String> expected = new ArrayList<>(rows);
            if (kit == AXE_SHIELD || kit == SWORD) expected.remove("heal_efficiency");
            if (kit == SMP) expected.remove("spear_techniques");
            assertEquals(expected, rows(view(p, kit)), kit.key);
        });
    }

    @Test
    void theOverloadWithoutAKitIsOverall() {
        PlayerProfile p = player(0.5);
        assertEquals(view(p, null), DossierView.of(p, PlayerReviewAnalyzer.analyze(p, c), c));
    }

    @Test
    void theReviewOfATabJudgesOnlyItsRows() {
        for (double level : new double[]{0.05, 0.99}) {
            PlayerProfile p = player(level);
            for (CombatKit kit : CombatKit.values()) {
                Set<String> shown = Set.copyOf(rows(view(p, kit)));
                PlayerReview r = PlayerReviewAnalyzer.analyze(p, kit, null, c);
                r.strengths.forEach(m -> assertTrue(shown.contains(m.metric), kit + " praises " + m.metric));
                r.weaknesses.forEach(m -> assertTrue(shown.contains(m.metric), kit + " blames " + m.metric));
            }
        }
        // Totems are by far the worst: Overall says so, the Sword tab never does
        PlayerProfile p = player(0.5);
        for (FightSample s : p.samples) s.avgRetotemTicks = 40.0;
        assertEquals("retotem", PlayerReviewAnalyzer.analyze(p, c).weaknesses.get(0).metric);
        PlayerReview sword = PlayerReviewAnalyzer.analyze(p, SWORD, null, c);
        assertFalse(sword.weaknesses.isEmpty());
        assertTrue(sword.weaknesses.stream().noneMatch(m -> m.metric.equals("retotem")));
        assertTrue(sword.recommendations.stream().noneMatch(t -> t.toLowerCase().contains("totem")),
                sword.recommendations.toString());
    }

    @Test
    void eachKitShowsItsOwnStyleTags() {
        PlayerProfile p = player(0.5);
        p.style = new CombatStyleProfile(Map.of(), StyleCalculator.allTags());
        List<String> everywhere = List.of("aggressive", "mobile", "technical", "ranged_fighter", "sustain_heavy",
                "balanced");
        Map<CombatKit, List<String>> own = Map.of(
                CRYSTAL, List.of("crystal_fighter", "cart_pvper", "totem_spammer", "fast_retotem"),
                MACE, List.of("mace_specialist", "elytra_mace", "shield_breaker", "shield_parry", "jump_resetter",
                        "totem_spammer", "fast_retotem"),
                SPEAR, List.of("spear_specialist", "combo_fighter", "cooldown_disciplined", "jump_resetter",
                        "totem_spammer", "fast_retotem"),
                SMP, List.of("spear_specialist", "shield_breaker", "shield_parry", "crit_heavy", "combo_fighter",
                        "cooldown_disciplined", "jump_resetter", "totem_spammer", "fast_retotem"),
                AXE_SHIELD, List.of("shield_breaker", "shield_parry", "crit_heavy", "combo_fighter",
                        "cooldown_disciplined", "jump_resetter"),
                SWORD, List.of("crit_heavy", "combo_fighter", "cooldown_disciplined", "jump_resetter"));
        for (CombatKit kit : CombatKit.values()) {
            Set<String> expected = new java.util.HashSet<>(everywhere);
            expected.addAll(own.get(kit));
            List<String> shown = tags(view(p, kit));
            assertEquals(expected, Set.copyOf(shown), kit.key);
            // In the order of the profile
            assertEquals(StyleCalculator.allTags().stream().filter(expected::contains).toList(), shown, kit.key);
        }
        assertEquals(StyleCalculator.allTags(), tags(view(p, null)), "Overall is not filtered");
        assertEquals(StyleCalculator.allTags(), p.style.tags(), "the profile's own style is not touched");
    }

    @Test
    void balancedWhenNoTagIsLeft() {
        PlayerProfile p = player(0.5);
        p.style = new CombatStyleProfile(Map.of(), List.of("crystal_fighter", "mace_specialist"));
        assertEquals(List.of("balanced"), tags(view(p, SWORD)));
        assertEquals(List.of("crystal_fighter"), tags(view(p, CRYSTAL)));
        assertEquals(List.of("crystal_fighter", "mace_specialist"), p.style.tags());
    }

    @Test
    void everyTabOfTheMenusIsFiltered() {
        PlayerProfile p = player(0.5);
        for (CombatKit kit : CombatKit.values()) {
            FightSample s = new FightSample();
            s.kit = kit;
            p.samples.add(s);
        }
        KitDossiers d = KitDossiers.of(p, c, KitDossiers.OVERALL);
        assertEquals(ALL_ROWS, rows(d.overall()));
        for (CombatKit kit : CombatKit.values()) {
            DossierView v = d.view(kit.key);
            assertFalse(rows(v).contains("mace_techniques") && kit != MACE, kit.key);
            assertEquals(kit == CRYSTAL || kit == MACE, !rows(v).contains("attack_charge"), kit.key);
        }
    }

    private static List<String> tags(DossierView v) {
        return v.styleTags().stream().map(Msg::key).map(k -> k.substring(k.lastIndexOf('.') + 1))
                .collect(Collectors.toList());
    }
}
