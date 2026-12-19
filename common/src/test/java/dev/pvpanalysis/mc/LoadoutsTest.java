package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.combat.OpGearRule;
import dev.pvpanalysis.core.combat.VoidReason;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.Loadout;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LoadoutsTest {
    private static HolderLookup.RegistryLookup<Enchantment> enchantments;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        enchantments = VanillaRegistries.createLookup().lookupOrThrow(Registries.ENCHANTMENT);
    }

    private static VoidReason check(ItemStack weapon) {
        List<Loadout.Enchant> enchants = new ArrayList<>();
        Loadouts.addEnchants(enchants, weapon);
        return OpGearRule.check(new Loadout(enchants, Loadouts.weaponDamage(weapon), 20, 0, Map.of()), new PvpConfig());
    }

    private static ItemStack enchanted(Item item, ResourceKey<Enchantment> key, int level) {
        ItemStack stack = new ItemStack(item);
        stack.enchant(enchantments.getOrThrow(key), level);
        return stack;
    }

    private static ItemStack withDamage(double amount, Operation operation) {
        ItemStack stack = new ItemStack(Items.NETHERITE_SWORD);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder().add(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(ResourceLocation.parse("test:op"), amount, operation),
                EquipmentSlotGroup.MAINHAND).build());
        return stack;
    }

    @Test
    void vanillaWeaponDamage() {
        assertEquals(1, Loadouts.weaponDamage(ItemStack.EMPTY), 1e-6);
        assertEquals(6, Loadouts.weaponDamage(new ItemStack(Items.MACE)), 1e-6);
        assertEquals(8, Loadouts.weaponDamage(new ItemStack(Items.NETHERITE_SWORD)), 1e-6);
        assertEquals(10, Loadouts.weaponDamage(new ItemStack(Items.NETHERITE_AXE)), 1e-6);
    }

    @Test
    void customWeaponDamage() {
        assertEquals(101, Loadouts.weaponDamage(withDamage(100, Operation.ADD_VALUE)), 1e-6);
        assertEquals(21, Loadouts.weaponDamage(withDamage(20, Operation.ADD_MULTIPLIED_TOTAL)), 1e-6);
        assertEquals(VoidReason.WEAPON_DAMAGE, check(withDamage(100, Operation.ADD_VALUE)));
    }

    @Test
    void everyVanillaEnchantmentIsLegalUpToItsMaximum() {
        assertNull(check(enchanted(Items.MACE, Enchantments.DENSITY, 5)));
        enchantments.listElements().forEach(e -> {
            assertNull(check(enchanted(Items.MACE, e.key(), e.value().getMaxLevel())), e.key().toString());
            assertEquals(VoidReason.ENCHANTMENT, check(enchanted(Items.MACE, e.key(), e.value().getMaxLevel() + 1)),
                    e.key().toString());
        });
    }
}
