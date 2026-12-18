package dev.pvpanalysis.fabric;

import dev.pvpanalysis.client.DossierClient;
import dev.pvpanalysis.network.OpenDossierPayload;
import dev.pvpanalysis.network.RequestDossierPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Client only (optional install): the dossier screen and its hotkey. */
public final class PvpAnalysisFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        KeyBindingHelper.registerKeyBinding(DossierClient.OPEN_KEY);
        ClientTickEvents.END_CLIENT_TICK.register(DossierClient::tick);
        ClientPlayNetworking.registerGlobalReceiver(OpenDossierPayload.TYPE,
                (payload, context) -> DossierClient.open(payload));
        DossierClient.init(new DossierClient.RequestSender() {
            @Override
            public boolean canSend() {
                return ClientPlayNetworking.canSend(RequestDossierPayload.TYPE);
            }

            @Override
            public void send() {
                ClientPlayNetworking.send(RequestDossierPayload.INSTANCE);
            }
        });
    }
}
