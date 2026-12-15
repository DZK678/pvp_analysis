package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.DisconnectCause;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla stores the details only after the channel is closed, so the server thread may see a timed out connection
 * as a normal quit. Here the cause is remembered before closing; whatever follows from the closing is ignored.
 */
@Mixin(Connection.class)
abstract class ConnectionMixin implements DisconnectCause {
    @Unique
    private volatile DisconnectionDetails pvpAnalysis$cause;

    @Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"))
    private void pvpAnalysis$disconnect(DisconnectionDetails details, CallbackInfo ci) {
        pvpAnalysis$setCause(details);
    }

    @Override
    public synchronized void pvpAnalysis$setCause(DisconnectionDetails details) {
        if (pvpAnalysis$cause == null) pvpAnalysis$cause = details;
    }

    @Override
    public DisconnectionDetails pvpAnalysis$getCause() {
        return pvpAnalysis$cause;
    }
}
