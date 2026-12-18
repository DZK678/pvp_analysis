package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrownEnderpearl.class)
abstract class ThrownEnderpearlMixin {
    /** Only reached once the owner was really teleported (NeoForge's teleport event may cancel it). */
    @Inject(method = "onHit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;resetCurrentImpulseContext()V"))
    private void pvpAnalysis$teleported(HitResult result, CallbackInfo ci) {
        if (((ThrownEnderpearl) (Object) this).getOwner() instanceof ServerPlayer player) {
            CombatHooks.pearlLanded(player);
        }
    }
}
