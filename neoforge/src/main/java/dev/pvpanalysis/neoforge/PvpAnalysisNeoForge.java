package dev.pvpanalysis.neoforge;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.client.DossierClient;
import dev.pvpanalysis.core.export.Environment;
import dev.pvpanalysis.mc.CombatHooks;
import dev.pvpanalysis.mc.PvpCommands;
import dev.pvpanalysis.mc.menu.DossierMenus;
import dev.pvpanalysis.network.DossierNetwork;
import dev.pvpanalysis.network.OpenDossierPayload;
import dev.pvpanalysis.network.RequestDossierPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Both dists: the analytics of the logical server (dedicated, singleplayer or Open to LAN) and the optional dossier
 * payloads, so vanilla clients may still join. The client part lives in {@link PvpAnalysisNeoForgeClient}.
 */
@Mod(Constants.MOD_ID)
public final class PvpAnalysisNeoForge {
    private static final String PROTOCOL = "1";

    public PvpAnalysisNeoForge(IEventBus modBus) {
        modBus.addListener(PvpAnalysisNeoForge::registerPayloads);

        // Server events: on a client they only fire for its integrated server
        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener((ServerStartingEvent e) ->
                CombatHooks.serverStarting(e.getServer(), version(Constants.MOD_ID)));
        bus.addListener((ServerStoppingEvent e) -> CombatHooks.serverStopping());
        bus.addListener((ServerTickEvent.Post e) -> CombatHooks.serverTick(e.getServer()));
        bus.addListener((RegisterCommandsEvent e) -> PvpCommands.register(e.getDispatcher(), environment()));
        DossierNetwork.setSender(new DossierNetwork.Sender() {
            @Override
            public boolean canSend(ServerPlayer player) {
                return player.connection.hasChannel(OpenDossierPayload.TYPE);
            }

            @Override
            public void send(ServerPlayer player, OpenDossierPayload payload) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        });
    }

    private static Environment environment() {
        return new Environment(version(Constants.MOD_ID), "neoforge", version("neoforge"), version("minecraft"));
    }

    private static String version(String mod) {
        return ModList.get().getModContainerById(mod).orElseThrow().getModInfo().getVersion().toString();
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL).optional();
        // Handlers run on the main thread. DossierClient is only resolved when the handler runs, which happens
        // only on a client, so a dedicated server never loads client classes.
        registrar.playToClient(OpenDossierPayload.TYPE, OpenDossierPayload.CODEC,
                (payload, context) -> DossierClient.open(payload));
        registrar.playToServer(RequestDossierPayload.TYPE, RequestDossierPayload.CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) DossierMenus.handleRequest(player);
                });
    }
}
