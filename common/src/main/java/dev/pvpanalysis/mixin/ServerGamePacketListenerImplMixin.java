package dev.pvpanalysis.mixin;

import dev.pvpanalysis.core.combat.LatencyProbe;
import dev.pvpanalysis.core.combat.SwingFilter;
import dev.pvpanalysis.mc.CombatConnection;
import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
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
abstract class ServerGamePacketListenerImplMixin implements CombatConnection {
    @Shadow
    public ServerPlayer player;
    @Unique
    private int pvpAnalysis$slotBefore;
    @Unique
    private final LatencyProbe pvpAnalysis$latency = new LatencyProbe();
    @Unique
    private final SwingFilter pvpAnalysis$swings = new SwingFilter();

    @Override
    public LatencyProbe pvpAnalysis$latency() {
        return pvpAnalysis$latency;
    }

    @Override
    public SwingFilter pvpAnalysis$swings() {
        return pvpAnalysis$swings;
    }

    /**
     * The packet shows the player leaving the ground upwards: a jump or knockback. The player has not been moved yet,
     * and vanilla has just set the vertical velocity to the player's jump power.
     */
    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/server/level/ServerPlayer;jumpFromGround()V"))
    private void pvpAnalysis$leftGround(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        CombatHooks.leftGround(player, packet.getY(player.getY()) - player.getY(), player.getDeltaMovement().y);
    }

    // Only the swing of the main hand, for missed mace smashes and for swings into the air; after the thread check,
    // as everything below
    @Inject(method = "handleAnimate", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$swing(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (packet.getHand() == InteractionHand.MAIN_HAND) {
            CombatHooks.swung(player);
            CombatHooks.checkAirSwing(player);
        }
    }

    // What a client sends right before the swing it causes; see SwingFilter
    @Inject(method = "handleInteract", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$interact(ServerboundInteractPacket packet, CallbackInfo ci) {
        CombatHooks.swingExplained(player);
    }

    @Inject(method = "handleUseItemOn", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$useItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        CombatHooks.swingExplained(player);
    }

    @Inject(method = "handleUseItem", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$useItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        CombatHooks.swingExplained(player);
    }

    @Inject(method = "handlePlayerAction", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$action(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        CombatHooks.playerAction(player, packet.getAction());
    }

    // The one swing that is sent before its reason: an item thrown out of an open inventory
    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$containerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        CombatHooks.menuClicked(player);
    }

    @Inject(method = "handlePlayerCommand", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void pvpAnalysis$command(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING) {
            CombatHooks.sprintStarted(player);
        }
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
