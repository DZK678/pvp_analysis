package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.model.Loadout;
import dev.pvpanalysis.core.model.StartLoadout;
import dev.pvpanalysis.mixin.AttributeInstanceAccessor;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Reads what {@link dev.pvpanalysis.core.combat.OpGearRule} judges, and the loadout a fight starts with. */
final class Loadouts {
    /** Attack damage of a bare hand. */
    private static final double PLAYER_ATTACK = 1;
    private static final Set<String> PROTECTION = Set.of("minecraft:protection", "minecraft:fire_protection",
            "minecraft:blast_protection", "minecraft:projectile_protection");
    /** A list of what is recorded, so an effect of another mod cannot end up in a shared dataset. */
    private static final Set<String> COMBAT_EFFECTS = Set.of("strength", "weakness", "speed", "slowness",
            "resistance", "fire_resistance", "regeneration", "absorption", "health_boost", "haste", "jump_boost",
            "slow_falling", "poison", "wither");

    private Loadouts() {
    }

    /**
     * @param weapon what the player has just dealt damage with, which may already have left the hand (a bow whose
     *               arrow lands later); empty when there is none
     */
    static Loadout read(ServerPlayer p, ItemStack weapon) {
        List<Loadout.Enchant> enchants = new ArrayList<>();
        addEnchants(enchants, weapon);
        for (EquipmentSlot slot : EquipmentSlot.values()) addEnchants(enchants, p.getItemBySlot(slot));

        Map<String, Integer> effects = new HashMap<>();
        Set<ResourceLocation> fromEffects = new HashSet<>();
        for (MobEffectInstance e : p.getActiveEffects()) {
            effects.put(e.getEffect().getRegisteredName(), e.getAmplifier() + 1);
            e.getEffect().value().createModifiers(e.getAmplifier(), (attribute, m) -> fromEffects.add(m.id()));
        }

        AttributeInstance attack = p.getAttribute(Attributes.ATTACK_DAMAGE);
        // The attribute may still hold the weapon of a moment ago: switching slots updates it only on the next tick
        double held = value(attack.getBaseValue(), without(attack.getModifiers(), fromEffects));
        double damage = Math.max(held, Math.max(weaponDamage(weapon), weaponDamage(p.getMainHandItem())));
        return new Loadout(enchants, damage, p.getMaxHealth(), extraAttack(p, attack, fromEffects), effects);
    }

    static StartLoadout start(ServerPlayer p) {
        Loadout now = read(p, ItemStack.EMPTY);
        List<Loadout.Enchant> armour = new ArrayList<>();
        for (ItemStack piece : p.getArmorSlots()) addEnchants(armour, piece);
        int protection = armour.stream().filter(e -> PROTECTION.contains(e.id())).mapToInt(Loadout.Enchant::level)
                .sum();
        Map<String, Integer> effects = new TreeMap<>();
        now.effects().forEach((id, level) -> {
            ResourceLocation effect = ResourceLocation.parse(id);
            if (effect.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)
                    && COMBAT_EFFECTS.contains(effect.getPath())) effects.put(effect.getPath(), level);
        });
        return new StartLoadout(p.getArmorValue(), p.getAttributeValue(Attributes.ARMOR_TOUGHNESS), protection,
                Math.round(now.weaponDamage() * 100) / 100.0, effects);
    }

    /** Commands change the base or add saved modifiers; custom armour and offhand items bring modifiers of their own. */
    private static double extraAttack(ServerPlayer p, AttributeInstance attack, Set<ResourceLocation> fromEffects) {
        List<AttributeModifier> extra = without(
                ((AttributeInstanceAccessor) attack).pvpAnalysis$permanentModifiers().values(), fromEffects);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot != EquipmentSlot.MAINHAND) extra.addAll(attackModifiers(p.getItemBySlot(slot), slot));
        }
        return value(attack.getBaseValue(), extra) - PLAYER_ATTACK;
    }

    static void addEnchants(List<Loadout.Enchant> out, ItemStack stack) {
        ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Holder<Enchantment> e : enchantments.keySet()) {
            out.add(new Loadout.Enchant(e.getRegisteredName(), enchantments.getLevel(e), e.value().getMaxLevel()));
        }
    }

    /** Attack damage of a plain player with this item in the main hand, without enchantments. */
    static double weaponDamage(ItemStack stack) {
        return value(PLAYER_ATTACK, attackModifiers(stack, EquipmentSlot.MAINHAND));
    }

    private static List<AttributeModifier> attackModifiers(ItemStack stack, EquipmentSlot slot) {
        List<AttributeModifier> out = new ArrayList<>();
        if (stack.isEmpty()) return out;
        stack.forEachModifier(slot, (attribute, m) -> {
            if (attribute.value() == Attributes.ATTACK_DAMAGE.value()) out.add(m);
        });
        return out;
    }

    private static List<AttributeModifier> without(Collection<AttributeModifier> modifiers, Set<ResourceLocation> ids) {
        List<AttributeModifier> out = new ArrayList<>(modifiers);
        out.removeIf(m -> ids.contains(m.id()));
        return out;
    }

    /** The same order of operations as {@code AttributeInstance.calculateValue}. */
    private static double value(double base, List<AttributeModifier> modifiers) {
        double sum = base;
        double multiplier = 1;
        double total = 1;
        for (AttributeModifier m : modifiers) {
            switch (m.operation()) {
                case ADD_VALUE -> sum += m.amount();
                case ADD_MULTIPLIED_BASE -> multiplier += m.amount();
                case ADD_MULTIPLIED_TOTAL -> total *= 1 + m.amount();
            }
        }
        return sum * multiplier * total;
    }
}
