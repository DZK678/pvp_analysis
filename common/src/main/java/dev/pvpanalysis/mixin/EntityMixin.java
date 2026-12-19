package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Lunge enchantment pushes its user this way. Knockback, explosions, riptide and fluids do not come here. */
@Mixin(Entity.class)
abstract class EntityMixin {
    @Inject(method = "addDeltaMovement", at = @At("HEAD"))
    private void pvpAnalysis$pushed(Vec3 push, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) CombatHooks.pushed(self, push);
    }
}
