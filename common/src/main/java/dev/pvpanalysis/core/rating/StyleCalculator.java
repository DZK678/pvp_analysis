package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.model.CombatStyleProfile;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.technique.Technique;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Turns raw fight counters into style coefficients and tags. */
public final class StyleCalculator {
    private record Tag(String coefficient, double threshold, String tag) {
    }

    /** Fights through long combos of sprint hits, which cannot be crits. */
    public static final String COMBO_FIGHTER = "combo_fighter";

    private static final List<Tag> TAGS = List.of(
            new Tag("mace", 0.4, "mace_specialist"),
            new Tag("shield_breaking", 0.4, "shield_breaker"),
            new Tag("crit", 0.45, "crit_heavy"),
            new Tag("totem_reliance", 0.5, "totem_spammer"),
            new Tag("aggression", 0.6, "aggressive"),
            new Tag("explosives", 0.4, "crystal_fighter"),
            new Tag("ranged", 0.4, "ranged_fighter"),
            new Tag("combo", 0.5, COMBO_FIGHTER),
            new Tag("mobility", 0.5, "mobile"),
            new Tag("sustain", 0.5, "sustain_heavy"),
            new Tag("technique", 0.5, "technical"),
            new Tag("elytra_mace", 0.5, "elytra_mace"),
            new Tag("spear", 0.4, "spear_specialist"),
            new Tag("shield_parry", 0.5, "shield_parry"),
            new Tag("retotem_speed", 0.6, "fast_retotem"),
            new Tag("cart", 0.3, "cart_pvper"),
            new Tag("attack_discipline", 0.7, "cooldown_disciplined"),
            new Tag("jump_reset", 0.5, "jump_resetter"));

    /** The tag of a player no other tag fits. */
    private static final String BALANCED = "balanced";

    private StyleCalculator() {
    }

    /** Every tag a profile can have. */
    public static List<String> allTags() {
        return Stream.concat(TAGS.stream().map(Tag::tag), Stream.of(BALANCED)).toList();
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
        s.put("elytra_mace", p.count(Technique.ELYTRA_MACE) / 2.0);
        s.put("spear", p.spearDamage / dealt);
        s.put("cart", p.cartDamage / dealt);
        // Present only when the fight measured them: a fight without blocks says nothing about parrying
        putIfMeasured(s, "shield_parry", SkillCalculator.shieldParryRate(p));
        Double jumpResets = SkillCalculator.jumpResetRate(p);
        putIfMeasured(s, "jump_reset", jumpResets == null ? null : jumpResets * 2);
        Double charge = SkillCalculator.avgAttackCharge(p);
        putIfMeasured(s, "attack_discipline", charge == null ? null : SkillCalculator.attackChargeScore(charge));
        Double retotem = SkillCalculator.avgRetotemTicks(p);
        putIfMeasured(s, "retotem_speed", retotem == null ? null : SkillCalculator.retotemScore(retotem));
        putIfMeasured(s, "heal_efficiency", SkillCalculator.healEfficiency(p));
        s.replaceAll((k, v) -> round(SkillCalculator.clamp(v)));
        return s;
    }

    private static void putIfMeasured(Map<String, Double> style, String key, Double value) {
        if (value != null) style.put(key, value);
    }

    /** Weighted mean of every coefficient over the fights that have it. */
    public static CombatStyleProfile profile(List<FightSample> samples) {
        Map<String, Double> sum = new TreeMap<>();
        Map<String, Double> weights = new TreeMap<>();
        for (FightSample s : samples) {
            s.style.forEach((k, v) -> {
                sum.merge(k, v * s.weight, Double::sum);
                weights.merge(k, s.weight, Double::sum);
            });
        }
        if (sum.isEmpty()) return CombatStyleProfile.EMPTY;
        sum.replaceAll((k, v) -> round(v / weights.get(k)));
        List<String> tags = new ArrayList<>();
        for (Tag t : TAGS) {
            if (sum.getOrDefault(t.coefficient(), 0.0) >= t.threshold()) tags.add(t.tag());
        }
        if (tags.isEmpty()) tags.add(BALANCED);
        return new CombatStyleProfile(sum, tags);
    }

    private static int used(ParticipantState p, String item) {
        return p.consumables.getOrDefault(item, 0);
    }

    static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
