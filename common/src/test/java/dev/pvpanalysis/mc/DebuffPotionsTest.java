package dev.pvpanalysis.mc;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebuffPotionsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static boolean debuff(Holder<Potion> potion) {
        return DebuffPotions.isDebuff(DebuffPotions.effects(
                PotionContents.createItemStack(Items.SPLASH_POTION, potion)));
    }

    @Test
    void harmfulPotionsAreDebuffs() {
        for (Holder<Potion> p : List.of(Potions.WEAKNESS, Potions.SLOWNESS, Potions.STRONG_SLOWNESS, Potions.POISON,
                Potions.HARMING)) assertTrue(debuff(p), p.getRegisteredName());
    }

    @Test
    void helpfulPotionsAreNot() {
        for (Holder<Potion> p : List.of(Potions.WATER, Potions.HEALING, Potions.SWIFTNESS, Potions.STRENGTH)) {
            assertFalse(debuff(p), p.getRegisteredName());
        }
    }

    @Test
    void turtleMasterIsThrownAtOneselfOnPurpose() {
        for (Holder<Potion> p : List.of(Potions.TURTLE_MASTER, Potions.STRONG_TURTLE_MASTER,
                Potions.LONG_TURTLE_MASTER)) assertFalse(debuff(p), p.getRegisteredName());
    }

    @Test
    void effectsTooShortToApplyAreNoHit() {
        List<MobEffectInstance> slowness = List.of(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200));
        assertTrue(DebuffPotions.lasts(slowness, 0.2));
        assertFalse(DebuffPotions.lasts(slowness, 0.1), "vanilla drops what ends within a second");
        assertTrue(DebuffPotions.lasts(List.of(new MobEffectInstance(MobEffects.HARM, 1)), 0.1));
    }
}
