package dev.pvpanalysis.fabric;

import dev.pvpanalysis.mc.menu.DossierMenus;
import dev.pvpanalysis.network.DossierNetwork;
import dev.pvpanalysis.network.OpenDossierPayload;
import dev.pvpanalysis.network.RequestDossierPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * Both sides: the dossier payload types. Fabric does not require clients to know a channel, and the server only
 * sends to clients for which {@link ServerPlayNetworking#canSend} is true, so vanilla clients are unaffected.
 */
public final class PvpAnalysisFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(OpenDossierPayload.TYPE, OpenDossierPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(RequestDossierPayload.TYPE, RequestDossierPayload.CODEC);
        // Runs on the server thread; the integrated server has no PvP core, so the request is ignored there
        ServerPlayNetworking.registerGlobalReceiver(RequestDossierPayload.TYPE,
                (payload, context) -> DossierMenus.handleRequest(context.player()));
        DossierNetwork.setSender(new DossierNetwork.Sender() {
            @Override
            public boolean canSend(ServerPlayer player) {
                return ServerPlayNetworking.canSend(player, OpenDossierPayload.TYPE);
            }

            @Override
            public void send(ServerPlayer player, OpenDossierPayload payload) {
                ServerPlayNetworking.send(player, payload);
            }
        });
    }
}
