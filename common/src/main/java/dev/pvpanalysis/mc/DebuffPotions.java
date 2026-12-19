package dev.pvpanalysis.mc;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;

import java.util.ArrayList;
import java.util.List;

/** Which thrown potions are debuffs, and how much of one a player gets. */
final class DebuffPotions {
    /** Vanilla drops splashed effects that would end within this many ticks. */
    private static final int MIN_DURATION = 20;

    private DebuffPotions() {
    }

    static List<MobEffectInstance> effects(ItemStack potion) {
        List<MobEffectInstance> effects = new ArrayList<>();
        potion.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).getAllEffects()
                .forEach(effects::add);
        return effects;
    }

    /** Has a harmful effect and is not a Turtle Master: Slowness with Resistance is thrown at oneself on purpose. */
    static boolean isDebuff(List<MobEffectInstance> effects) {
        boolean turtleMaster = effects.stream().anyMatch(e -> e.is(MobEffects.MOVEMENT_SLOWDOWN))
                && effects.stream().anyMatch(e -> e.is(MobEffects.DAMAGE_RESISTANCE));
        return !turtleMaster && effects.stream().anyMatch(DebuffPotions::harmful);
    }

    private static boolean harmful(MobEffectInstance e) {
        return e.getEffect().value().getCategory() == MobEffectCategory.HARMFUL;
    }

    /**
     * The share of the potion's duration or instant damage the target gets, by the rules of
     * {@code ThrownPotion.applySplash}.
     */
    static double splashDose(ThrownPotion potion, LivingEntity target, boolean direct) {
        if (!target.isAffectedByPotions() || target.level() != potion.level()
                || !potion.getBoundingBox().inflate(ThrownPotion.SPLASH_RANGE, ThrownPotion.SPLASH_RANGE / 2,
                ThrownPotion.SPLASH_RANGE).intersects(target.getBoundingBox())) return 0;
        double distance = Math.sqrt(potion.distanceToSqr(target));
        if (distance >= ThrownPotion.SPLASH_RANGE) return 0;
        double density = direct ? 1 : 1 - distance / ThrownPotion.SPLASH_RANGE;
        return lasts(effects(potion.getItem()), density) ? density : 0;
    }

    /** True when at least one harmful effect survives being scaled by the density. */
    static boolean lasts(List<MobEffectInstance> effects, double density) {
        return effects.stream().filter(DebuffPotions::harmful).anyMatch(e -> e.getEffect().value().isInstantenous()
                || e.isInfiniteDuration() || (int) (density * e.getDuration() + 0.5) > MIN_DURATION);
    }
}
