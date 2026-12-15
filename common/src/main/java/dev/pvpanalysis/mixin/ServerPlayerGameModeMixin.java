package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
    /** Captured before use: the stack may be empty afterwards. */
    @Unique
    private String pvpAnalysis$thrown;

    @Inject(method = "useItem", at = @At("HEAD"))
    private void pvpAnalysis$beforeUse(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                       CallbackInfoReturnable<InteractionResult> cir) {
        pvpAnalysis$thrown = CombatHooks.isThrowable(stack) ? CombatHooks.itemId(stack) : null;
    }

    @Inject(method = "useItem", at = @At("RETURN"))
    private void pvpAnalysis$afterUse(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                      CallbackInfoReturnable<InteractionResult> cir) {
        if (!cir.getReturnValue().consumesAction()) return;
        if (pvpAnalysis$thrown != null) CombatHooks.itemConsumed(player, pvpAnalysis$thrown);
        else CombatHooks.activity(player);
    }

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void pvpAnalysis$beforeUseOn(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                         BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        CombatHooks.blockInteraction(player);
    }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void pvpAnalysis$afterUseOn(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                        BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        CombatHooks.blockInteraction(null);
    }
}
