package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RespawnAnchorBlock.class)
abstract class RespawnAnchorBlockMixin {
    /** A player or a dispenser (no entity) has put glowstone in. */
    @Inject(method = "charge", at = @At("TAIL"))
    private static void pvpAnalysis$charged(Entity entity, Level level, BlockPos pos, BlockState state,
                                            CallbackInfo ci) {
        if (entity instanceof ServerPlayer player) CombatHooks.anchorCharged(player);
    }
}
