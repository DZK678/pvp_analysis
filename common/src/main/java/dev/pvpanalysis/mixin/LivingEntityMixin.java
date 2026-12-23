package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    @Inject(method = "checkTotemDeathProtection", at = @At("RETURN"))
    private void pvpAnalysis$totem(DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object) this instanceof ServerPlayer self) CombatHooks.totemPopped(self, source);
    }

    // Only when the player is told of their own swing: the client answers that with a swing packet
    @Inject(method = "swing(Lnet/minecraft/world/InteractionHand;Z)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerChunkCache;broadcastAndSend(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V"))
    private void pvpAnalysis$shownSwing(InteractionHand hand, boolean updateSelf, CallbackInfo ci) {
        if (hand == InteractionHand.MAIN_HAND && (Object) this instanceof ServerPlayer self) {
            CombatHooks.swingShown(self);
        }
    }
}
