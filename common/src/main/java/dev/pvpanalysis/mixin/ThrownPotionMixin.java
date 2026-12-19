package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownPotion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla only calls both methods on the server. */
@Mixin(ThrownPotion.class)
abstract class ThrownPotionMixin {
    // Before the effects: instant damage may kill the opponent and end the fight
    @Inject(method = "applySplash", at = @At("HEAD"))
    private void pvpAnalysis$splash(Iterable<MobEffectInstance> effects, Entity direct, CallbackInfo ci) {
        CombatHooks.potionSplashed((ThrownPotion) (Object) this, direct);
    }

    @ModifyArg(method = "makeAreaOfEffectCloud", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private Entity pvpAnalysis$cloud(Entity cloud) {
        CombatHooks.potionCloud((ThrownPotion) (Object) this, cloud);
        return cloud;
    }
}
