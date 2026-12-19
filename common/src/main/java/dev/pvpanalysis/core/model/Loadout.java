package dev.pvpanalysis.core.model;

import java.util.List;
import java.util.Map;

/**
 * What a player fights with right now, as far as it can break vanilla limits.
 *
 * @param enchants     on the weapon, in the offhand and on the armour
 * @param weaponDamage base attack damage with the weapon's own modifiers, without enchantments and effects
 * @param maxHealth    with every modifier
 * @param extraAttack  attack damage that comes from neither the weapon nor an effect; 0 for a vanilla player
 * @param effects      effect id to level, from 1; includes instant damage being dealt right now
 */
public record Loadout(List<Enchant> enchants, double weaponDamage, double maxHealth, double extraAttack,
                      Map<String, Integer> effects) {
    public record Enchant(String id, int level, int maxLevel) {
    }
}
