package dev.pvpanalysis.core.cost;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Prices gear, consumables, armour wear and lost loot using the config value table. */
public final class CombatCostTracker {
    public static final String TOTEM = "minecraft:totem_of_undying";
    public static final String XP_BOTTLE = "minecraft:experience_bottle";
    /** Items whose use in combat is counted as spent resources. */
    private static final Set<String> CONSUMABLES = Set.of(
            TOTEM, "minecraft:golden_apple", "minecraft:enchanted_golden_apple", "minecraft:ender_pearl",
            "minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion", "minecraft:wind_charge",
            XP_BOTTLE);

    private final Supplier<PvpConfig> config;

    public CombatCostTracker(Supplier<PvpConfig> config) {
        this.config = config;
    }

    public static boolean isConsumable(String itemId) {
        return CONSUMABLES.contains(itemId);
    }

    private double baseValue(String itemId) {
        PvpConfig c = config.get();
        Double v = c.itemValues.get(itemId);
        if (v == null && itemId.endsWith("_shulker_box")) v = c.itemValues.get("minecraft:shulker_box");
        return v != null ? v : c.defaultItemValue;
    }

    /** Value of the whole stack: (base + enchant bonus) * count + contents. */
    public double valueOf(ItemInfo item) {
        if (item.count() <= 0) return 0;
        int levels = item.enchants().values().stream().mapToInt(Integer::intValue).sum();
        double value = (baseValue(item.id()) + levels * config.get().enchantLevelValue) * item.count();
        for (ItemInfo inner : item.contents()) value += valueOf(inner);
        return value;
    }

    public double valueOf(Collection<ItemInfo> items) {
        return items.stream().mapToDouble(this::valueOf).sum();
    }

    public double consumedValue(Map<String, Integer> consumables, int armorWear) {
        double value = armorWear * config.get().armorWearPointValue;
        for (Map.Entry<String, Integer> e : consumables.entrySet()) value += baseValue(e.getKey()) * e.getValue();
        return value;
    }

    /** Aggregates identical items into "id x count = value" lines, most valuable first. */
    public List<FightRecord.LostItem> priceLoot(Collection<ItemInfo> items) {
        Map<String, FightRecord.LostItem> byId = new TreeMap<>();
        for (ItemInfo item : items) addLoot(byId, item);
        List<FightRecord.LostItem> result = new ArrayList<>(byId.values());
        result.sort((a, b) -> Double.compare(b.value, a.value));
        return result;
    }

    private void addLoot(Map<String, FightRecord.LostItem> byId, ItemInfo item) {
        if (item.count() <= 0) return;
        FightRecord.LostItem line = byId.computeIfAbsent(item.id(), FightRecord.LostItem::new);
        line.count += item.count();
        double contents = valueOf(item.contents());
        line.value += valueOf(item) - contents;
        for (ItemInfo inner : item.contents()) addLoot(byId, inner);
    }
}
