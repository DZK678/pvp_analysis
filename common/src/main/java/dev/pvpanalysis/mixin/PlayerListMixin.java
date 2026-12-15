package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Used instead of loader events: Fabric's DISCONNECT may fire on the network thread. This runs on the server thread
 * and before the player is saved, which killOnCombatLog relies on.
 */
@Mixin(PlayerList.class)
abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void pvpAnalysis$quit(ServerPlayer player, CallbackInfo ci) {
        CombatHooks.playerQuit(player);
    }

    @Inject(method = "placeNewPlayer", at = @At("RETURN"))
    private void pvpAnalysis$join(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
        CombatHooks.playerJoined(player);
    }
}
