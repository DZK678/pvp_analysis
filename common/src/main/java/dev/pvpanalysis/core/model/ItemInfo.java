package dev.pvpanalysis.core.model;

import java.util.List;
import java.util.Map;

/**
 * Minecraft-free description of an item stack.
 *
 * @param slot     where it was found ("head", "mainhand", "hotbar_3"...), may be null
 * @param enchants enchantment id to level
 * @param contents items inside (shulker boxes), possibly empty
 */
public record ItemInfo(String id, int count, String slot, Map<String, Integer> enchants,
                       int damage, int maxDamage, List<ItemInfo> contents) {
    public static final ItemInfo EMPTY = new ItemInfo("minecraft:air", 0, null, Map.of(), 0, 0, List.of());

    public static ItemInfo of(String id, int count) {
        return new ItemInfo(id, count, null, Map.of(), 0, 0, List.of());
    }

    public static ItemInfo of(String id, int count, Map<String, Integer> enchants) {
        return new ItemInfo(id, count, null, enchants, 0, 0, List.of());
    }

    public WeaponKind weaponKind() {
        return WeaponKind.of(id);
    }

    public boolean isBreachMace() {
        return weaponKind() == WeaponKind.MACE && enchants.getOrDefault("minecraft:breach", 0) > 0;
    }
}
