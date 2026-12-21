package dev.pvpanalysis.fabric;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.export.Environment;
import dev.pvpanalysis.mc.CombatHooks;
import dev.pvpanalysis.mc.PvpCommands;
import dev.pvpanalysis.mc.menu.DossierMenus;
import dev.pvpanalysis.network.DossierNetwork;
import dev.pvpanalysis.network.OpenDossierPayload;
import dev.pvpanalysis.network.RequestDossierPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/**
 * Both sides: the analytics of the logical server (dedicated, singleplayer or Open to LAN) and the dossier payloads.
 * Fabric does not require clients to know a channel, and the server only sends to clients for which
 * {@link ServerPlayNetworking#canSend} is true, so vanilla clients are unaffected.
 */
public final class PvpAnalysisFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        // Server events: on a client they only fire for its integrated server
        ServerLifecycleEvents.SERVER_STARTING.register(server ->
                CombatHooks.serverStarting(server, version(Constants.MOD_ID)));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> CombatHooks.serverStopping());
        ServerTickEvents.END_SERVER_TICK.register(CombatHooks::serverTick);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, selection) ->
                PvpCommands.register(dispatcher, environment()));

        PayloadTypeRegistry.playS2C().register(OpenDossierPayload.TYPE, OpenDossierPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(RequestDossierPayload.TYPE, RequestDossierPayload.CODEC);
        // Runs on the server thread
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

    private static Environment environment() {
        return new Environment(version(Constants.MOD_ID), "fabric", version("fabricloader"), version("minecraft"));
    }

    private static String version(String mod) {
        return FabricLoader.getInstance().getModContainer(mod).orElseThrow().getMetadata().getVersion()
                .getFriendlyString();
    }
}
