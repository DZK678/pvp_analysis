package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.Loadout;

import java.util.Map;

/** Tells gear, effects and attributes that only commands can give from what vanilla survival allows. */
public final class OpGearRule {
    private static final double MAX_HEALTH = 20;
    /** Attributes are sums of floats and doubles. */
    private static final double EPSILON = 1e-4;
    /** Highest vanilla level; Resistance IV is Turtle Master, Absorption IV an enchanted golden apple. */
    private static final Map<String, Integer> MAX_EFFECT_LEVELS = Map.of(
            "minecraft:strength", 2,
            "minecraft:resistance", 4,
            "minecraft:absorption", 4,
            "minecraft:instant_damage", 2,
            "minecraft:regeneration", 2);

    private OpGearRule() {
    }

    /** @return the first limit the loadout breaks; null when it is fine or {@code ignoreOpGear} is off */
    public static VoidReason check(Loadout l, PvpConfig c) {
        if (!c.ignoreOpGear) return null;
        if (l.enchants().stream().anyMatch(e -> e.level() > e.maxLevel())) return VoidReason.ENCHANTMENT;
        if (l.maxHealth() > MAX_HEALTH + EPSILON || Math.abs(l.extraAttack()) > EPSILON) return VoidReason.ATTRIBUTE;
        if (l.weaponDamage() > c.maxWeaponAttackDamage + EPSILON) return VoidReason.WEAPON_DAMAGE;
        for (Map.Entry<String, Integer> e : l.effects().entrySet()) {
            if (e.getValue() > MAX_EFFECT_LEVELS.getOrDefault(e.getKey(), Integer.MAX_VALUE)) return VoidReason.EFFECT;
        }
        return null;
    }
}
