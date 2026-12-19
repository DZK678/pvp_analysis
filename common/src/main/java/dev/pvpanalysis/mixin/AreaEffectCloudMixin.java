package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AreaEffectCloud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(AreaEffectCloud.class)
abstract class AreaEffectCloudMixin {
    /** {@code victims.put(entity, ...)}: the cloud is about to apply its effects to this entity. */
    @ModifyArg(method = "tick", index = 0, at = @At(value = "INVOKE",
            target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", remap = false))
    private Object pvpAnalysis$victim(Object victim) {
        if (victim instanceof ServerPlayer player) CombatHooks.cloudTouched((AreaEffectCloud) (Object) this, player);
        return victim;
    }
}
