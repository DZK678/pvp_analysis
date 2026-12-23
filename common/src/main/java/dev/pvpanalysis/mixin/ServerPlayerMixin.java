package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
    // Not at HEAD: another mod may cancel the death before this point
    @Inject(method = "die", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;dropAllDeathLoot(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private void pvpAnalysis$dying(DamageSource source, CallbackInfo ci) {
        CombatHooks.playerDying((ServerPlayer) (Object) this, source);
    }

    @Inject(method = "setGameMode", at = @At("RETURN"))
    private void pvpAnalysis$gameMode(GameType mode, CallbackInfoReturnable<Boolean> cir) {
        CombatHooks.gameModeChanged((ServerPlayer) (Object) this);
    }

    @Inject(method = "crit", at = @At("HEAD"))
    private void pvpAnalysis$crit(Entity target, CallbackInfo ci) {
        CombatHooks.criticalHit((ServerPlayer) (Object) this, target);
    }

    @Inject(method = "completeUsingItem", at = @At("HEAD"))
    private void pvpAnalysis$consume(CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.isUsingItem() && !self.getUseItem().isEmpty()) {
            CombatHooks.itemConsumed(self, CombatHooks.itemId(self.getUseItem()));
            CombatHooks.useFinished(self);
        }
    }
}
