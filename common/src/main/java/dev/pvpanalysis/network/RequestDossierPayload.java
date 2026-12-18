package dev.pvpanalysis.network;

import dev.pvpanalysis.Constants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: open my own dossier (the hotkey). Optional, like {@link OpenDossierPayload}. */
public record RequestDossierPayload() implements CustomPacketPayload {
    public static final RequestDossierPayload INSTANCE = new RequestDossierPayload();
    public static final Type<RequestDossierPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "request_dossier"));
    public static final StreamCodec<FriendlyByteBuf, RequestDossierPayload> CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<RequestDossierPayload> type() {
        return TYPE;
    }
}
