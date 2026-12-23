package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatConnection;
import dev.pvpanalysis.mc.DisconnectCause;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class ServerCommonPacketListenerImplMixin {
    @Shadow
    @Final
    protected Connection connection;

    // A kick closes the connection only after its packet was sent; the client may hang up before that
    @Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"))
    private void pvpAnalysis$disconnect(DisconnectionDetails details, CallbackInfo ci) {
        ((DisconnectCause) connection).pvpAnalysis$setCause(details);
    }

    // On the network thread, so that waiting for the server tick stays out of the time: nothing but the probe may be
    // touched here. Never cancelled, the pong may belong to an anticheat
    @Inject(method = "handlePong", at = @At("HEAD"))
    private void pvpAnalysis$pong(ServerboundPongPacket packet, CallbackInfo ci) {
        if ((Object) this instanceof CombatConnection c) {
            c.pvpAnalysis$latency().answered(packet.getId(), System.nanoTime());
        }
    }
}
