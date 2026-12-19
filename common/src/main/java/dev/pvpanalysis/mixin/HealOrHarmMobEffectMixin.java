package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Instant damage from any source, and instant health from drunk, splash and lingering potions; the indirect source is
 * whoever used the potion.
 */
@Mixin(targets = "net.minecraft.world.effect.HealOrHarmMobEffect")
abstract class HealOrHarmMobEffectMixin {
    @Shadow
    @Final
    private boolean isHarm;

    @Inject(method = "applyInstantenousEffect", at = @At("HEAD"))
    private void pvpAnalysis$heal(Entity source, Entity indirectSource, LivingEntity target, int amplifier,
                                  double effectiveness, CallbackInfo ci) {
        // The same test vanilla uses to choose between healing and harming
        if (isHarm == target.isInvertedHealAndHarm() && indirectSource instanceof ServerPlayer healer
                && target instanceof ServerPlayer patient) {
            CombatHooks.instantHeal(healer, patient);
        }
        pvpAnalysis$harm(target, amplifier);
    }

    @Inject(method = "applyInstantenousEffect", at = @At("RETURN"))
    private void pvpAnalysis$harmed(Entity source, Entity indirectSource, LivingEntity target, int amplifier,
                                    double effectiveness, CallbackInfo ci) {
        if (target instanceof ServerPlayer) CombatHooks.instantDamageFinished();
    }

    // Tipped arrows and /effect
    @Inject(method = "applyEffectTick", at = @At("HEAD"))
    private void pvpAnalysis$tick(LivingEntity target, int amplifier, CallbackInfoReturnable<Boolean> cir) {
        pvpAnalysis$harm(target, amplifier);
    }

    @Inject(method = "applyEffectTick", at = @At("RETURN"))
    private void pvpAnalysis$ticked(LivingEntity target, int amplifier, CallbackInfoReturnable<Boolean> cir) {
        if (target instanceof ServerPlayer) CombatHooks.instantDamageFinished();
    }

    @Unique
    private void pvpAnalysis$harm(LivingEntity target, int amplifier) {
        if (isHarm != target.isInvertedHealAndHarm() && target instanceof ServerPlayer player) {
            CombatHooks.instantDamageStarted(player, amplifier);
        }
    }
}
