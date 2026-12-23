package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    public ServerPlayer player;
    @Unique
    private int pvpAnalysis$slotBefore;

    /**
     * The packet shows the player leaving the ground upwards: a jump or knockback. The player has not been moved yet,
     * and vanilla has just set the vertical velocity to the player's jump power.
     */
    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/server/level/ServerPlayer;jumpFromGround()V"))
    private void pvpAnalysis$leftGround(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        CombatHooks.leftGround(player, packet.getY(player.getY()) - player.getY(), player.getDeltaMovement().y);
    }

    // Only the swing of the main hand, and only for missed mace smashes; after the thread check, as below
    @Inject(method = "handleAnimate", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$swing(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (packet.getHand() == InteractionHand.MAIN_HAND) CombatHooks.swung(player);
    }

    // After the thread check: HEAD would also run on the network thread
    @Inject(method = "handleSetCarriedItem", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$beforeSlot(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        pvpAnalysis$slotBefore = player.getInventory().selected;
    }

    @Inject(method = "handleSetCarriedItem", at = @At("TAIL"))
    private void pvpAnalysis$afterSlot(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        CombatHooks.slotChanged(player, pvpAnalysis$slotBefore, player.getInventory().selected);
    }
}
