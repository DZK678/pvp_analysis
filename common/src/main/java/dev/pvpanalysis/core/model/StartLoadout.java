package dev.pvpanalysis.core.model;

import java.util.Map;

/** What a player brought into a fight, as numbers: no names, custom or otherwise. */
public final class StartLoadout {
    public int armorPoints;
    public double armorToughness;
    /** Sum of the levels of Protection, Fire, Blast and Projectile Protection on the armour. */
    public int protectionEpf;
    /** Of the weapon in hand, without enchantments and effects. */
    public double weaponAttackDamage;
    /** Combat effects only, by their vanilla id without the namespace, to level from 1. */
    public Map<String, Integer> effectsAtStart;

    public StartLoadout(int armorPoints, double armorToughness, int protectionEpf, double weaponAttackDamage,
                        Map<String, Integer> effectsAtStart) {
        this.armorPoints = armorPoints;
        this.armorToughness = armorToughness;
        this.protectionEpf = protectionEpf;
        this.weaponAttackDamage = weaponAttackDamage;
        this.effectsAtStart = effectsAtStart;
    }
}
