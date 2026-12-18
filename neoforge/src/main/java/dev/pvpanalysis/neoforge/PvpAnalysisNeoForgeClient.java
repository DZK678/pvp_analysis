package dev.pvpanalysis.neoforge;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.client.DossierClient;
import dev.pvpanalysis.network.RequestDossierPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client only (optional install): the dossier hotkey. */
@Mod(value = Constants.MOD_ID, dist = Dist.CLIENT)
public final class PvpAnalysisNeoForgeClient {
    public PvpAnalysisNeoForgeClient(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(DossierClient.OPEN_KEY));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> DossierClient.tick(Minecraft.getInstance()));
        DossierClient.init(new DossierClient.RequestSender() {
            @Override
            public boolean canSend() {
                var connection = Minecraft.getInstance().getConnection();
                return connection != null && connection.hasChannel(RequestDossierPayload.TYPE);
            }

            @Override
            public void send() {
                PacketDistributor.sendToServer(RequestDossierPayload.INSTANCE);
            }
        });
    }
}
