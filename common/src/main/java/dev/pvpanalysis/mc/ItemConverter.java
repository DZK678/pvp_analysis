package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** ItemStack to Minecraft-free {@link ItemInfo}. */
final class ItemConverter {
    private static final int MAX_NESTING = 3;
    private static final String[] ARMOR_SLOTS = {"feet", "legs", "chest", "head"};

    private ItemConverter() {
    }

    static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static ItemInfo convert(ItemStack stack, String slot) {
        return convert(stack, slot, 0);
    }

    private static ItemInfo convert(ItemStack stack, String slot, int depth) {
        if (stack.isEmpty()) return ItemInfo.EMPTY;
        Map<String, Integer> enchants = new TreeMap<>();
        addEnchants(enchants, stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY));
        addEnchants(enchants, stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY));
        List<ItemInfo> contents = new ArrayList<>();
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null && depth < MAX_NESTING) {
            for (ItemStack inner : container.nonEmptyItems()) contents.add(convert(inner, null, depth + 1));
        }
        return new ItemInfo(id(stack), stack.getCount(), slot, enchants,
                stack.getDamageValue(), stack.getMaxDamage(), contents);
    }

    private static void addEnchants(Map<String, Integer> out, ItemEnchantments enchantments) {
        for (Holder<Enchantment> e : enchantments.keySet()) {
            e.unwrapKey().ifPresent(k -> out.put(k.location().toString(), enchantments.getLevel(e)));
        }
    }

    /** Armour, hotbar and offhand, and the diagnostics of the start of a fight. */
    static PlayerSnapshot snapshot(ServerPlayer player) {
        Inventory inv = player.getInventory();
        List<ItemInfo> gear = new ArrayList<>();
        for (int i = 0; i < inv.armor.size(); i++) add(gear, inv.armor.get(i), ARMOR_SLOTS[i]);
        add(gear, inv.offhand.get(0), "offhand");
        for (int i = 0; i < Inventory.getSelectionSize(); i++) add(gear, inv.items.get(i), "hotbar_" + (i + 1));
        float max = player.getMaxHealth();
        return new PlayerSnapshot(player.getScoreboardName(), gear, Loadouts.start(player),
                max <= 0 ? Double.NaN : player.getHealth() / max, player.connection.latency());
    }

    static List<ItemInfo> inventory(ServerPlayer player) {
        Inventory inv = player.getInventory();
        List<ItemInfo> all = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) add(all, inv.getItem(i), null);
        return all;
    }

    private static void add(List<ItemInfo> out, ItemStack stack, String slot) {
        if (!stack.isEmpty()) out.add(convert(stack, slot));
    }
}
