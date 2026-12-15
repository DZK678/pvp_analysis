package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.model.CombatStyleProfile;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.technique.Technique;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Turns raw fight counters into style coefficients and tags. */
public final class StyleCalculator {
    private record Tag(String coefficient, double threshold, String tag) {
    }

    private static final List<Tag> TAGS = List.of(
            new Tag("mace", 0.4, "mace_specialist"),
            new Tag("shield_breaking", 0.4, "shield_breaker"),
            new Tag("crit", 0.45, "crit_heavy"),
            new Tag("totem_reliance", 0.5, "totem_spammer"),
            new Tag("aggression", 0.6, "aggressive"),
            new Tag("explosives", 0.4, "crystal_fighter"),
            new Tag("ranged", 0.4, "ranged_fighter"),
            new Tag("combo", 0.5, "combo_fighter"),
            new Tag("mobility", 0.5, "mobile"),
            new Tag("sustain", 0.5, "sustain_heavy"),
            new Tag("technique", 0.5, "technical"));

    private StyleCalculator() {
    }

    public static Map<String, Double> fightStyle(ParticipantState p, double durationSeconds) {
        Map<String, Double> s = new TreeMap<>();
        double dealt = Math.max(p.dealt, 1e-9);
        double hitsPerSecond = (p.meleeHits + p.rangedHits) / Math.max(durationSeconds, 1);
        double techniques = p.techniques.entrySet().stream()
                .filter(e -> e.getKey() != Technique.COMBO).mapToDouble(e -> e.getKey().weight * e.getValue()).sum();

        s.put("mace", p.maceDamage / dealt);
        s.put("explosives", p.explosionDamage / dealt);
        s.put("ranged", p.rangedDamage / dealt);
        s.put("shield_breaking", p.shieldsDisabled / 2.0);
        s.put("crit", SkillCalculator.critRate(p));
        s.put("combo", (p.maxCombo - 1) / 5.0);
        s.put("totem_reliance", p.totemsPopped / 3.0);
        s.put("sustain", (used(p, "minecraft:golden_apple") + 2 * used(p, "minecraft:enchanted_golden_apple")) / 5.0);
        s.put("mobility", (used(p, "minecraft:ender_pearl") + used(p, "minecraft:wind_charge")) / 6.0);
        s.put("technique", techniques / 4.0);
        s.put("aggression", (p.initiator ? 0.3 : 0)
                + 0.4 * SkillCalculator.damageRatio(p.dealt, p.taken) + 0.3 * Math.min(1, hitsPerSecond));
        s.replaceAll((k, v) -> round(SkillCalculator.clamp(v)));
        return s;
    }

    public static CombatStyleProfile profile(List<FightSample> samples) {
        Map<String, Double> sum = new TreeMap<>();
        double weights = 0;
        for (FightSample s : samples) {
            weights += s.weight;
            s.style.forEach((k, v) -> sum.merge(k, v * s.weight, Double::sum));
        }
        if (weights == 0) return CombatStyleProfile.EMPTY;
        double total = weights;
        sum.replaceAll((k, v) -> round(v / total));
        List<String> tags = new ArrayList<>();
        for (Tag t : TAGS) {
            if (sum.getOrDefault(t.coefficient(), 0.0) >= t.threshold()) tags.add(t.tag());
        }
        if (tags.isEmpty()) tags.add("balanced");
        return new CombatStyleProfile(sum, tags);
    }

    private static int used(ParticipantState p, String item) {
        return p.consumables.getOrDefault(item, 0);
    }

    static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
